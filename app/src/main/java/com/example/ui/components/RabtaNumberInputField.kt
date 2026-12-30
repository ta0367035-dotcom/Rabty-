package com.example.ui.components

import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.defaultMinSize
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.text.input.InputTransformation
import androidx.compose.foundation.text.input.OutputTransformation
import androidx.compose.foundation.text.input.TextFieldBuffer
import androidx.compose.foundation.text.input.TextFieldLineLimits
import androidx.compose.foundation.text.input.TextFieldState
import androidx.compose.foundation.text.input.delete
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.LocalTextStyle
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.TextFieldColors
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.takeOrElse
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.VisualTransformation
import androidx.compose.ui.unit.dp

/**
 * State-based InputTransformation backed directly by Compose Foundation 1.7 TextFieldBuffer.
 * Eliminates the value-based TextField/onValueChange IME roundtrip that caused digit doubling
 * and double-backspacing on Android numeric keypads (KeyboardType.Number / streaming IMEs).
 */
class RabtaNumericFilterTransformation(
    private val allowSpaceAndDash: Boolean = false,
    private val allowPlus: Boolean = false,
    private val maxLength: Int = 18
) : InputTransformation {
    override fun TextFieldBuffer.transformInput() {
        for (i in length - 1 downTo 0) {
            val ch = charAt(i)
            val allowed = ch.isDigit() ||
                (allowSpaceAndDash && (ch == ' ' || ch == '-')) ||
                (allowPlus && ch == '+' && i == 0)
            if (!allowed) {
                delete(i, i + 1)
            }
        }
        if (length > maxLength) {
            delete(maxLength, length)
        }
    }
}

private val MaskDigitsOutputTransformation = OutputTransformation {
    for (i in 0 until length) {
        replace(i, i + 1, "\u2022")
    }
}

fun TextFieldState.setTextProgrammatically(newText: String) {
    edit {
        replace(0, length, newText)
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun RabtaOutlinedNumberField(
    state: TextFieldState,
    modifier: Modifier = Modifier,
    enabled: Boolean = true,
    isError: Boolean = false,
    allowSpaceAndDash: Boolean = false,
    allowPlus: Boolean = false,
    maxLength: Int = 18,
    maskDigits: Boolean = false,
    imeAction: ImeAction = ImeAction.Done,
    onKeyboardAction: (() -> Unit)? = null,
    label: @Composable (() -> Unit)? = null,
    placeholder: @Composable (() -> Unit)? = null,
    leadingIcon: @Composable (() -> Unit)? = null,
    trailingIcon: @Composable (() -> Unit)? = null,
    shape: Shape = RoundedCornerShape(12.dp),
    textStyle: TextStyle = LocalTextStyle.current,
    colors: TextFieldColors = OutlinedTextFieldDefaults.colors(),
    contentPadding: PaddingValues = OutlinedTextFieldDefaults.contentPadding()
) {
    val interactionSource = remember { MutableInteractionSource() }
    val textColor = textStyle.color.takeOrElse {
        MaterialTheme.colorScheme.onSurface
    }
    val mergedTextStyle = textStyle.merge(TextStyle(color = textColor))
    val inputTransformation = remember(allowSpaceAndDash, allowPlus, maxLength) {
        RabtaNumericFilterTransformation(
            allowSpaceAndDash = allowSpaceAndDash,
            allowPlus = allowPlus,
            maxLength = maxLength
        )
    }

    BasicTextField(
        state = state,
        modifier = modifier.defaultMinSize(
            minWidth = OutlinedTextFieldDefaults.MinWidth,
            minHeight = OutlinedTextFieldDefaults.MinHeight
        ),
        enabled = enabled,
        lineLimits = TextFieldLineLimits.SingleLine,
        textStyle = mergedTextStyle,
        keyboardOptions = KeyboardOptions(
            keyboardType = KeyboardType.Number,
            autoCorrectEnabled = false,
            imeAction = imeAction
        ),
        onKeyboardAction = onKeyboardAction?.let { action ->
            androidx.compose.foundation.text.input.KeyboardActionHandler { action() }
        },
        inputTransformation = inputTransformation,
        outputTransformation = if (maskDigits) MaskDigitsOutputTransformation else null,
        cursorBrush = SolidColor(MaterialTheme.colorScheme.primary),
        interactionSource = interactionSource,
        decorator = { innerTextField ->
            OutlinedTextFieldDefaults.DecorationBox(
                value = state.text.toString(),
                innerTextField = innerTextField,
                enabled = enabled,
                singleLine = true,
                visualTransformation = VisualTransformation.None,
                interactionSource = interactionSource,
                isError = isError,
                label = label,
                placeholder = placeholder,
                leadingIcon = leadingIcon,
                trailingIcon = trailingIcon,
                colors = colors,
                contentPadding = contentPadding,
                container = {
                    OutlinedTextFieldDefaults.Container(
                        enabled = enabled,
                        isError = isError,
                        interactionSource = interactionSource,
                        colors = colors,
                        shape = shape
                    )
                }
            )
        }
    )
}
