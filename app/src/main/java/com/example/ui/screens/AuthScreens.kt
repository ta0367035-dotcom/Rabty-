package com.example.ui.screens

import android.app.Activity
import android.content.Intent
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.text.input.rememberTextFieldState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.*
import androidx.compose.material.icons.outlined.CloudUpload
import androidx.compose.material.icons.outlined.HourglassTop
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.credentials.CredentialManager
import androidx.credentials.GetCredentialRequest
import androidx.credentials.exceptions.GetCredentialCancellationException
import com.google.android.libraries.identity.googleid.GetGoogleIdOption
import com.google.android.libraries.identity.googleid.GoogleIdTokenCredential
import kotlinx.coroutines.launch
import coil.compose.AsyncImage
import com.example.R
import com.example.data.CountryList
import com.example.firebase.RabtaAuthManager
import com.example.firebase.findActivity
import com.example.localization.AppLanguage
import com.example.localization.RabtaStrings
import com.example.ui.RabtaViewModel
import com.example.ui.Screen
import com.example.ui.components.RabtaOutlinedNumberField
import com.example.ui.theme.*
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.drop

@Composable
fun SplashScreen(viewModel: RabtaViewModel) {
    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(
                Brush.verticalGradient(
                    colors = listOf(Color(0xFFFFFFFF), Color(0xFFF3F8F5))
                )
            ),
        contentAlignment = Alignment.Center
    ) {
        Column(
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.Center,
            modifier = Modifier.padding(24.dp)
        ) {
            com.example.ui.components.RabtaLogoEmblem(size = 148.dp)

            Spacer(modifier = Modifier.height(24.dp))

            Text(
                text = "رابطہ | Rabta",
                fontSize = 34.sp,
                fontWeight = FontWeight.Bold,
                color = RabtaLightTextPrimary
            )

            Spacer(modifier = Modifier.height(8.dp))

            Text(
                text = "ہر وقت، ہر جگہ، آپ کے ساتھ",
                fontSize = 18.sp,
                fontWeight = FontWeight.SemiBold,
                color = RabtaGreenPrimary
            )

            Spacer(modifier = Modifier.height(4.dp))

            Text(
                text = "Connect Everyone, Everywhere",
                fontSize = 14.sp,
                fontWeight = FontWeight.Medium,
                color = RabtaGoldDark
            )

            Spacer(modifier = Modifier.height(36.dp))

            CircularProgressIndicator(
                color = RabtaGreenPrimary,
                modifier = Modifier.size(32.dp),
                strokeWidth = 3.dp
            )

            Spacer(modifier = Modifier.height(28.dp))

            Surface(
                shape = RoundedCornerShape(20.dp),
                color = RabtaGreenPrimary.copy(alpha = 0.08f)
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    modifier = Modifier.padding(horizontal = 14.dp, vertical = 7.dp)
                ) {
                    Icon(
                        imageVector = Icons.Default.Lock,
                        contentDescription = null,
                        tint = RabtaGreenPrimary,
                        modifier = Modifier.size(16.dp)
                    )
                    Spacer(modifier = Modifier.width(8.dp))
                    Text(
                        text = "Protected in transit via Firebase",
                        fontSize = 12.sp,
                        fontWeight = FontWeight.Medium,
                        color = RabtaGreenPrimary
                    )
                }
            }
        }
    }
}

@Composable
fun OnboardingScreen(viewModel: RabtaViewModel, language: AppLanguage) {
    val scrollState = rememberScrollState()
    val authError by viewModel.authErrorMessage.collectAsState()

    Scaffold(
        containerColor = MaterialTheme.colorScheme.background
    ) { padding ->
        Box(
            modifier = Modifier
                .fillMaxSize()
                .padding(padding),
            contentAlignment = Alignment.TopCenter
        ) {
        Column(
            modifier = Modifier
                .widthIn(max = 520.dp)
                .fillMaxSize()
                .navigationBarsPadding()
                .verticalScroll(scrollState)
                .padding(24.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.SpaceBetween
        ) {
            Column(horizontalAlignment = Alignment.CenterHorizontally) {
                Spacer(modifier = Modifier.height(16.dp))

                com.example.ui.components.RabtaLogoEmblem(size = 180.dp)

                Spacer(modifier = Modifier.height(22.dp))

                Text(
                    text = "Welcome to Rabta",
                    fontSize = 28.sp,
                    fontWeight = FontWeight.Bold,
                    color = RabtaGreenPrimary
                )

                Text(
                    text = "رابطہ میں خوش آمدید",
                    fontSize = 22.sp,
                    fontWeight = FontWeight.Medium,
                    color = RabtaGoldDark
                )

                Spacer(modifier = Modifier.height(6.dp))

                Text(
                    text = "ہر وقت، ہر جگہ، آپ کے ساتھ",
                    fontSize = 14.sp,
                    fontWeight = FontWeight.SemiBold,
                    color = RabtaGreenSecondary
                )

                Spacer(modifier = Modifier.height(10.dp))

                Text(
                    text = "Private messaging, dual-SIM calling, and offline Direct SMS. Internet voice/video calls are coming soon.",
                    textAlign = TextAlign.Center,
                    fontSize = 14.sp,
                    lineHeight = 20.sp,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }

            Spacer(modifier = Modifier.height(24.dp))

            Column(
                horizontalAlignment = Alignment.CenterHorizontally,
                modifier = Modifier.fillMaxWidth()
            ) {
                authError?.let { msg ->
                    Card(
                        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.errorContainer),
                        shape = RoundedCornerShape(12.dp),
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(bottom = 12.dp)
                    ) {
                        Text(
                            text = msg,
                            color = MaterialTheme.colorScheme.onErrorContainer,
                            fontSize = 13.sp,
                            modifier = Modifier.padding(12.dp)
                        )
                    }
                }

                Text(
                    text = RabtaStrings.get("terms_agree", language),
                    textAlign = TextAlign.Center,
                    fontSize = 12.sp,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.padding(horizontal = 16.dp)
                )

                Row(
                    horizontalArrangement = Arrangement.Center,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    TextButton(
                        onClick = { viewModel.navigateTo(Screen.TERMS_PRIVACY) },
                        modifier = Modifier.testTag("btn_onboarding_terms")
                    ) {
                        Text(
                            text = RabtaStrings.get("terms_conditions", language),
                            fontSize = 12.sp,
                            fontWeight = FontWeight.SemiBold,
                            color = RabtaGreenPrimary
                        )
                    }
                    Text("•", fontSize = 12.sp, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    TextButton(
                        onClick = { viewModel.navigateTo(Screen.TERMS_PRIVACY) },
                        modifier = Modifier.testTag("btn_onboarding_privacy")
                    ) {
                        Text(
                            text = RabtaStrings.get("privacy_policy", language),
                            fontSize = 12.sp,
                            fontWeight = FontWeight.SemiBold,
                            color = RabtaGreenPrimary
                        )
                    }
                }

                Spacer(modifier = Modifier.height(8.dp))

                Button(
                    onClick = { viewModel.acceptTermsAndContinue() },
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(52.dp)
                        .testTag("btn_agree_continue"),
                    colors = ButtonDefaults.buttonColors(containerColor = RabtaGreenPrimary),
                    shape = RoundedCornerShape(12.dp)
                ) {
                    Text(
                        text = RabtaStrings.get("agree_continue", language),
                        fontSize = 16.sp,
                        fontWeight = FontWeight.Bold,
                        color = Color.White
                    )
                }

                Spacer(modifier = Modifier.height(10.dp))

                TextButton(
                    onClick = { viewModel.navigateTo(Screen.LANGUAGE_SETTINGS) },
                    modifier = Modifier.testTag("btn_choose_language")
                ) {
                    Icon(Icons.Default.Language, contentDescription = null, tint = RabtaGreenPrimary)
                    Spacer(modifier = Modifier.width(6.dp))
                    Text(
                        text = "Language: ${language.displayName} (${language.nativeName})",
                        color = RabtaGreenPrimary,
                        fontSize = 14.sp
                    )
                }
            }
        }
        }
    }
}


@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun PhoneRegistrationScreen(viewModel: RabtaViewModel, language: AppLanguage) {
    BackHandler { viewModel.navigateTo(Screen.ONBOARDING) }

    val context = LocalContext.current
    val activity = remember(context) { context.findActivity() }

    var selectedCountry by remember { mutableStateOf(viewModel.regCountry.value) }
    val phoneState = rememberTextFieldState(initialText = viewModel.regPhoneNumber.value)
    var showCountryPicker by remember { mutableStateOf(false) }

    val isBusy by viewModel.isAuthBusy.collectAsState()
    val authError by viewModel.authErrorMessage.collectAsState()
    val isSmsConfigIssue by viewModel.isSmsConfigIssue.collectAsState()

    LaunchedEffect(phoneState) {
        snapshotFlow { phoneState.text.toString() }
            .distinctUntilChanged()
            .drop(1)
            .collect { viewModel.clearAuthError() }
    }

    Scaffold(
        topBar = {
            TopAppBar(
                title = { Text(RabtaStrings.get("verify_number_title", language)) },
                navigationIcon = {
                    IconButton(onClick = { viewModel.navigateTo(Screen.ONBOARDING) }) {
                        Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = "Back")
                    }
                },
                colors = TopAppBarDefaults.topAppBarColors(
                    containerColor = RabtaGreenPrimary,
                    titleContentColor = Color.White,
                    navigationIconContentColor = Color.White
                )
            )
        }
    ) { padding ->
        Box(
            modifier = Modifier
                .fillMaxSize()
                .padding(padding),
            contentAlignment = Alignment.TopCenter
        ) {
            Column(
                modifier = Modifier
                    .widthIn(max = 520.dp)
                    .fillMaxSize()
                    .navigationBarsPadding()
                    .imePadding()
                    .verticalScroll(rememberScrollState())
                    .padding(24.dp),
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.SpaceBetween
            ) {
                Column(
                    horizontalAlignment = Alignment.CenterHorizontally,
                    modifier = Modifier.fillMaxWidth()
                ) {
                    com.example.ui.components.RabtaLogoEmblem(size = 96.dp)
                    Spacer(modifier = Modifier.height(14.dp))
                    Text(
                        text = "Enter your country code and mobile number. Rabta will send a 6-digit SMS verification code directly to your phone.",
                        fontSize = 14.sp,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        textAlign = TextAlign.Center
                    )

                    Spacer(modifier = Modifier.height(18.dp))

                    Text(
                        text = RabtaStrings.get("select_country", language),
                        fontSize = 12.sp,
                        fontWeight = FontWeight.SemiBold,
                        color = RabtaGreenPrimary,
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(start = 4.dp, bottom = 6.dp)
                    )

                    Surface(
                        onClick = { showCountryPicker = true },
                        modifier = Modifier
                            .fillMaxWidth()
                            .testTag("country_selector_btn"),
                        shape = RoundedCornerShape(14.dp),
                        color = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.45f),
                        border = BorderStroke(1.5.dp, RabtaGreenPrimary.copy(alpha = 0.55f))
                    ) {
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(horizontal = 16.dp, vertical = 14.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.SpaceBetween
                        ) {
                            Row(verticalAlignment = Alignment.CenterVertically) {
                                Text(text = selectedCountry.flag, fontSize = 24.sp)
                                Spacer(modifier = Modifier.width(12.dp))
                                Column {
                                    Text(
                                        text = selectedCountry.name,
                                        fontSize = 16.sp,
                                        fontWeight = FontWeight.SemiBold,
                                        color = MaterialTheme.colorScheme.onSurface
                                    )
                                    Text(
                                        text = "Tap to switch country (${CountryList.allCountries.size} countries)",
                                        fontSize = 11.sp,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant
                                    )
                                }
                            }
                            Row(verticalAlignment = Alignment.CenterVertically) {
                                Surface(
                                    color = RabtaGreenPrimary.copy(alpha = 0.14f),
                                    shape = RoundedCornerShape(8.dp)
                                ) {
                                    Text(
                                        text = selectedCountry.dialCode,
                                        fontSize = 15.sp,
                                        color = RabtaGreenPrimary,
                                        fontWeight = FontWeight.Bold,
                                        modifier = Modifier.padding(horizontal = 10.dp, vertical = 4.dp)
                                    )
                                }
                                Spacer(modifier = Modifier.width(6.dp))
                                Icon(
                                    imageVector = Icons.Default.ArrowDropDown,
                                    contentDescription = "Choose Country",
                                    tint = RabtaGreenPrimary
                                )
                            }
                        }
                    }

                    Spacer(modifier = Modifier.height(10.dp))

                    // Quick-select pills for primary international corridors
                    LazyRow(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        items(CountryList.quickSelectCountries) { country ->
                            val isSelected = selectedCountry.code == country.code
                            FilterChip(
                                selected = isSelected,
                                onClick = {
                                    selectedCountry = country
                                    viewModel.clearAuthError()
                                },
                                label = {
                                    Text(
                                        text = "${country.flag} ${country.code} ${country.dialCode}",
                                        fontSize = 12.sp,
                                        fontWeight = if (isSelected) FontWeight.Bold else FontWeight.Medium
                                    )
                                },
                                modifier = Modifier.testTag("quick_country_${country.code}")
                            )
                        }
                    }

                    Spacer(modifier = Modifier.height(14.dp))

                    // WhatsApp-style split dial-code box + TextFieldValue phone input (prevents IME digit doubling)
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(10.dp)
                    ) {
                        Surface(
                            onClick = { showCountryPicker = true },
                            shape = RoundedCornerShape(12.dp),
                            border = BorderStroke(1.5.dp, RabtaGreenPrimary.copy(alpha = 0.5f)),
                            color = MaterialTheme.colorScheme.surface,
                            modifier = Modifier
                                .height(56.dp)
                                .testTag("country_dial_code_box")
                        ) {
                            Box(
                                contentAlignment = Alignment.Center,
                                modifier = Modifier.padding(horizontal = 14.dp)
                            ) {
                                Text(
                                    text = selectedCountry.dialCode,
                                    fontSize = 16.sp,
                                    fontWeight = FontWeight.Bold,
                                    color = RabtaGreenPrimary
                                )
                            }
                        }

                        val examplePlaceholder = when (selectedCountry.code) {
                            "SA" -> "50 123 4567"
                            "PK" -> "300 1234567"
                            "AE" -> "50 123 4567"
                            "GB" -> "7700 900123"
                            "US", "CA" -> "415 555 2671"
                            else -> "300 1234567"
                        }

                        RabtaOutlinedNumberField(
                            state = phoneState,
                            allowSpaceAndDash = true,
                            allowPlus = false,
                            maxLength = 18,
                            imeAction = ImeAction.Done,
                            onKeyboardAction = {
                                if (!isBusy) {
                                    viewModel.sendPhoneOtp(activity, selectedCountry, phoneState.text.toString())
                                }
                            },
                            label = { Text(RabtaStrings.get("phone_number", language)) },
                            placeholder = { Text(examplePlaceholder) },
                            modifier = Modifier
                                .weight(1f)
                                .testTag("phone_input"),
                            shape = RoundedCornerShape(12.dp)
                        )
                    }

                    val rawInputText = phoneState.text.toString()
                    val normalizedPreview = remember(selectedCountry, rawInputText) {
                        RabtaAuthManager.formatE164PhoneNumber(selectedCountry.dialCode, rawInputText)
                    }
                    if (rawInputText.isNotBlank()) {
                        Spacer(modifier = Modifier.height(6.dp))
                        Text(
                            text = if (normalizedPreview != null) {
                                "SMS OTP will be sent to $normalizedPreview"
                            } else {
                                when (selectedCountry.code) {
                                    "PK" -> "Enter a valid Pakistan number (e.g. 0300 1234567)"
                                    "SA" -> "Enter a valid Saudi Arabia number (e.g. 050 123 4567)"
                                    else -> "Enter a valid mobile number for ${selectedCountry.name}"
                                }
                            },
                            fontSize = 12.sp,
                            color = if (normalizedPreview != null) RabtaGreenPrimary else MaterialTheme.colorScheme.onSurfaceVariant,
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(horizontal = 4.dp)
                        )
                    }

                    if (authError != null) {
                        Spacer(modifier = Modifier.height(16.dp))
                        Card(
                            colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.errorContainer),
                            shape = RoundedCornerShape(12.dp),
                            modifier = Modifier
                                .fillMaxWidth()
                                .testTag("phone_auth_error_card")
                        ) {
                            Column(modifier = Modifier.padding(14.dp)) {
                                Text(
                                    text = authError ?: "",
                                    color = MaterialTheme.colorScheme.onErrorContainer,
                                    fontSize = 13.sp,
                                    fontWeight = FontWeight.Medium
                                )
                                if (isSmsConfigIssue) {
                                    Spacer(modifier = Modifier.height(6.dp))
                                    Text(
                                        text = "Rabta login is by mobile number only — there is no email or Google login. SMS sending is not switched on yet, so please try again later.",
                                        color = MaterialTheme.colorScheme.onErrorContainer,
                                        fontSize = 12.sp
                                    )
                                }
                            }
                        }
                    }
                }

                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(top = 24.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp),
                    horizontalAlignment = Alignment.CenterHorizontally
                ) {
                    Button(
                        onClick = {
                            viewModel.sendPhoneOtp(activity, selectedCountry, phoneState.text.toString())
                        },
                        enabled = !isBusy,
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(52.dp)
                            .testTag("btn_next_otp"),
                        colors = ButtonDefaults.buttonColors(containerColor = RabtaGreenPrimary),
                        shape = RoundedCornerShape(12.dp)
                    ) {
                        if (isBusy) {
                            CircularProgressIndicator(
                                modifier = Modifier.size(22.dp),
                                strokeWidth = 2.dp,
                                color = Color.White
                            )
                            Spacer(modifier = Modifier.width(10.dp))
                            Text("Sending SMS OTP...", fontSize = 16.sp, fontWeight = FontWeight.Bold, color = Color.White)
                        } else {
                            Text(
                                text = RabtaStrings.get("send_otp_btn", language),
                                fontSize = 16.sp,
                                fontWeight = FontWeight.Bold,
                                color = Color.White
                            )
                        }
                    }
                }
            }
        }

        if (showCountryPicker) {
            var searchQuery by remember { mutableStateOf("") }
            val filteredCountries = remember(searchQuery) {
                if (searchQuery.isBlank()) CountryList.allCountries
                else CountryList.allCountries.filter {
                    it.name.contains(searchQuery, ignoreCase = true) ||
                        it.dialCode.contains(searchQuery) ||
                        it.code.contains(searchQuery, ignoreCase = true)
                }
            }

            ModalBottomSheet(
                onDismissRequest = { showCountryPicker = false }
            ) {
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(16.dp)
                ) {
                    Text(
                        text = RabtaStrings.get("select_country", language),
                        fontSize = 18.sp,
                        fontWeight = FontWeight.Bold
                    )
                    Spacer(modifier = Modifier.height(12.dp))
                    OutlinedTextField(
                        value = searchQuery,
                        onValueChange = { searchQuery = it },
                        placeholder = { Text("Search country or code...") },
                        leadingIcon = { Icon(Icons.Default.Search, contentDescription = null) },
                        modifier = Modifier
                            .fillMaxWidth()
                            .testTag("country_search_input"),
                        shape = RoundedCornerShape(10.dp),
                        singleLine = true
                    )
                    Spacer(modifier = Modifier.height(12.dp))
                    LazyColumn(modifier = Modifier.heightIn(max = 380.dp)) {
                        items(filteredCountries) { country ->
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .clickable {
                                        selectedCountry = country
                                        showCountryPicker = false
                                    }
                                    .padding(vertical = 12.dp, horizontal = 8.dp),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.SpaceBetween
                            ) {
                                Row(verticalAlignment = Alignment.CenterVertically) {
                                    Text(text = country.flag, fontSize = 22.sp)
                                    Spacer(modifier = Modifier.width(12.dp))
                                    Text(text = country.name, fontSize = 16.sp)
                                }
                                Text(
                                    text = country.dialCode,
                                    fontSize = 15.sp,
                                    fontWeight = FontWeight.SemiBold,
                                    color = RabtaGreenPrimary
                                )
                            }
                            HorizontalDivider(color = MaterialTheme.colorScheme.surfaceVariant)
                        }
                    }
                }
            }
        }
    }
}


@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun OtpVerificationScreen(viewModel: RabtaViewModel, language: AppLanguage) {
    BackHandler { viewModel.navigateTo(Screen.PHONE_REGISTRATION) }

    val context = LocalContext.current
    val activity = remember(context) { context.findActivity() }
    val otpState = rememberTextFieldState(initialText = "")
    val otpCode = otpState.text.toString()
    var secondsRemaining by remember { mutableStateOf(60) }

    val isBusy by viewModel.isAuthBusy.collectAsState()
    val authError by viewModel.authErrorMessage.collectAsState()
    val currentIsBusy by rememberUpdatedState(isBusy)

    LaunchedEffect(otpState) {
        snapshotFlow { otpState.text.toString() }
            .distinctUntilChanged()
            .drop(1)
            .collect { digits ->
                viewModel.clearAuthError()
                if (digits.length == 6 && !currentIsBusy) {
                    viewModel.verifyOtpAndSignIn(digits)
                }
            }
    }

    LaunchedEffect(secondsRemaining) {
        if (secondsRemaining > 0) {
            kotlinx.coroutines.delay(1000)
            secondsRemaining--
        }
    }

    Scaffold(
        topBar = {
            TopAppBar(
                title = { Text(RabtaStrings.get("otp_verify_title", language)) },
                navigationIcon = {
                    IconButton(onClick = { viewModel.navigateTo(Screen.PHONE_REGISTRATION) }) {
                        Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = "Back")
                    }
                },
                colors = TopAppBarDefaults.topAppBarColors(
                    containerColor = RabtaGreenPrimary,
                    titleContentColor = Color.White,
                    navigationIconContentColor = Color.White
                )
            )
        }
    ) { padding ->
        Box(
            modifier = Modifier
                .fillMaxSize()
                .padding(padding),
            contentAlignment = Alignment.TopCenter
        ) {
            Column(
                modifier = Modifier
                    .widthIn(max = 520.dp)
                    .fillMaxSize()
                    .navigationBarsPadding()
                    .imePadding()
                    .verticalScroll(rememberScrollState())
                    .padding(24.dp),
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.SpaceBetween
            ) {
                Column(horizontalAlignment = Alignment.CenterHorizontally) {
                    val formattedTarget = remember(viewModel.regCountry.value, viewModel.regPhoneNumber.value) {
                        RabtaAuthManager.formatE164PhoneNumber(
                            viewModel.regCountry.value.dialCode,
                            viewModel.regPhoneNumber.value
                        ) ?: "${viewModel.regCountry.value.dialCode} ${viewModel.regPhoneNumber.value}"
                    }
                    Text(
                        text = "${RabtaStrings.get("otp_sent_to", language)} $formattedTarget",
                        fontSize = 14.sp,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        textAlign = TextAlign.Center
                    )
                    TextButton(
                        onClick = { viewModel.navigateTo(Screen.PHONE_REGISTRATION) },
                        modifier = Modifier.testTag("btn_change_number")
                    ) {
                        Text("Wrong number? Edit", color = RabtaGreenPrimary, fontSize = 13.sp, fontWeight = FontWeight.SemiBold)
                    }

                    Spacer(modifier = Modifier.height(12.dp))

                    // 6-digit visual OTP cell display
                    Row(
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                        modifier = Modifier.padding(bottom = 16.dp)
                    ) {
                        for (idx in 0 until 6) {
                            val charAt = otpCode.getOrNull(idx)?.toString() ?: ""
                            val isActiveBox = idx == otpCode.length || (otpCode.length == 6 && idx == 5)
                            Surface(
                                shape = RoundedCornerShape(10.dp),
                                color = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.45f),
                                modifier = Modifier
                                    .size(44.dp, 50.dp)
                                    .border(
                                        width = if (isActiveBox) 2.dp else 1.dp,
                                        color = if (charAt.isNotEmpty() || isActiveBox) RabtaGreenPrimary else MaterialTheme.colorScheme.outlineVariant,
                                        shape = RoundedCornerShape(10.dp)
                                    )
                            ) {
                                Box(contentAlignment = Alignment.Center) {
                                    Text(
                                        text = charAt.ifEmpty { "•" },
                                        fontSize = 20.sp,
                                        fontWeight = FontWeight.Bold,
                                        color = if (charAt.isNotEmpty()) RabtaGreenPrimary else MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.4f)
                                    )
                                }
                            }
                        }
                    }

                    RabtaOutlinedNumberField(
                        state = otpState,
                        allowSpaceAndDash = false,
                        allowPlus = false,
                        maxLength = 6,
                        imeAction = ImeAction.Done,
                        onKeyboardAction = {
                            if (otpCode.length == 6 && !isBusy) {
                                viewModel.verifyOtpAndSignIn(otpCode)
                            }
                        },
                        label = { Text("Enter 6-Digit SMS OTP") },
                        modifier = Modifier
                            .fillMaxWidth()
                            .testTag("otp_input"),
                        shape = RoundedCornerShape(12.dp),
                        textStyle = LocalTextStyle.current.copy(
                            fontSize = 22.sp,
                            letterSpacing = 6.sp,
                            textAlign = TextAlign.Center,
                            fontWeight = FontWeight.Bold
                        )
                    )

                    if (authError != null) {
                        Spacer(modifier = Modifier.height(14.dp))
                        Card(
                            colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.errorContainer),
                            shape = RoundedCornerShape(10.dp),
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            Text(
                                text = authError ?: "",
                                color = MaterialTheme.colorScheme.onErrorContainer,
                                fontSize = 13.sp,
                                modifier = Modifier.padding(12.dp)
                            )
                        }
                    }

                    Spacer(modifier = Modifier.height(18.dp))

                    if (secondsRemaining > 0) {
                        Text(
                            text = "Resend SMS code in 00:${if (secondsRemaining < 10) "0$secondsRemaining" else secondsRemaining}",
                            fontSize = 13.sp,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    } else {
                        TextButton(
                            enabled = !isBusy,
                            onClick = {
                                secondsRemaining = 60
                                viewModel.resendPhoneOtp(activity)
                            }
                        ) {
                            Text("Resend SMS Code", color = RabtaGreenPrimary, fontWeight = FontWeight.Bold)
                        }
                    }
                }

                Button(
                    onClick = { viewModel.verifyOtpAndSignIn(otpCode) },
                    enabled = otpCode.length == 6 && !isBusy,
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(52.dp)
                        .padding(top = 8.dp)
                        .testTag("btn_verify_otp"),
                    colors = ButtonDefaults.buttonColors(containerColor = RabtaGreenPrimary),
                    shape = RoundedCornerShape(12.dp)
                ) {
                    if (isBusy) {
                        CircularProgressIndicator(
                            modifier = Modifier.size(22.dp),
                            strokeWidth = 2.dp,
                            color = Color.White
                        )
                        Spacer(modifier = Modifier.width(10.dp))
                        Text("Verifying...", fontSize = 16.sp, fontWeight = FontWeight.Bold, color = Color.White)
                    } else {
                        Text(
                            text = RabtaStrings.get("verify_btn", language),
                            fontSize = 16.sp,
                            fontWeight = FontWeight.Bold,
                            color = Color.White
                        )
                    }
                }
            }
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun ProfileSetupScreen(viewModel: RabtaViewModel, language: AppLanguage) {
    val context = LocalContext.current
    val credentialManager = remember(context) { CredentialManager.create(context) }
    BackHandler { viewModel.signOutUser(credentialManager) }

    var fullName by remember { mutableStateOf(viewModel.regFullName.value) }
    var statusBio by remember { mutableStateOf(viewModel.regStatusBio.value.ifBlank { "Available on Rabta" }) }
    var photoUri by remember { mutableStateOf(viewModel.regPhotoUri.value) }

    val isBusy by viewModel.isAuthBusy.collectAsState()
    val authError by viewModel.authErrorMessage.collectAsState()

    val photoPickerLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.PickVisualMedia()
    ) { uri ->
        if (uri != null) {
            runCatching {
                context.contentResolver.takePersistableUriPermission(
                    uri,
                    Intent.FLAG_GRANT_READ_URI_PERMISSION
                )
            }
            photoUri = uri.toString()
        }
    }

    Scaffold(
        topBar = {
            TopAppBar(
                title = { Text("Profile Information") },
                actions = {
                    TextButton(
                        onClick = { viewModel.signOutUser(credentialManager) }
                    ) {
                        Text("Sign Out", color = Color.White)
                    }
                },
                colors = TopAppBarDefaults.topAppBarColors(
                    containerColor = RabtaGreenPrimary,
                    titleContentColor = Color.White
                )
            )
        }
    ) { padding ->
        Box(
            modifier = Modifier
                .fillMaxSize()
                .padding(padding),
            contentAlignment = Alignment.TopCenter
        ) {
        Column(
            modifier = Modifier
                .widthIn(max = 520.dp)
                .fillMaxSize()
                .navigationBarsPadding()
                .imePadding()
                .verticalScroll(rememberScrollState())
                .padding(24.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.SpaceBetween
        ) {
            Column(horizontalAlignment = Alignment.CenterHorizontally) {
                Text(
                    text = "Complete your Rabta profile with your display name and an optional profile photo.",
                    fontSize = 14.sp,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    textAlign = TextAlign.Center
                )

                Spacer(modifier = Modifier.height(22.dp))

                Box(
                    modifier = Modifier
                        .size(112.dp)
                        .testTag("profile_photo_picker")
                        .clickable {
                            photoPickerLauncher.launch(
                                PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly)
                            )
                        },
                    contentAlignment = Alignment.BottomEnd
                ) {
                    Box(
                        modifier = Modifier
                            .fillMaxSize()
                            .clip(CircleShape)
                            .background(RabtaGreenPrimary.copy(alpha = 0.14f))
                            .border(2.5.dp, RabtaGold, CircleShape),
                        contentAlignment = Alignment.Center
                    ) {
                        if (photoUri.isNotBlank()) {
                            AsyncImage(
                                model = photoUri,
                                contentDescription = "Selected profile photo",
                                contentScale = ContentScale.Fit,
                                modifier = Modifier.fillMaxSize()
                            )
                        } else {
                            Icon(
                                imageVector = Icons.Default.CameraAlt,
                                contentDescription = "Choose profile photo",
                                tint = RabtaGreenPrimary,
                                modifier = Modifier.size(38.dp)
                            )
                        }
                    }

                    Surface(
                        shape = CircleShape,
                        color = RabtaGreenPrimary,
                        modifier = Modifier
                            .size(32.dp)
                            .border(2.dp, Color.White, CircleShape)
                    ) {
                        Box(contentAlignment = Alignment.Center) {
                            Icon(
                                imageVector = Icons.Default.Edit,
                                contentDescription = "Edit photo",
                                tint = Color.White,
                                modifier = Modifier.size(16.dp)
                            )
                        }
                    }
                }

                Spacer(modifier = Modifier.height(8.dp))

                Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                    TextButton(
                        onClick = {
                            photoPickerLauncher.launch(
                                PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly)
                            )
                        }
                    ) {
                        Text(if (photoUri.isBlank()) "Add Profile Photo" else "Change Photo", color = RabtaGreenPrimary)
                    }
                    if (photoUri.isNotBlank()) {
                        TextButton(onClick = { photoUri = "" }) {
                            Text("Remove", color = MaterialTheme.colorScheme.error)
                        }
                    }
                }

                Spacer(modifier = Modifier.height(16.dp))

                OutlinedTextField(
                    value = fullName,
                    onValueChange = {
                        fullName = it
                        viewModel.clearAuthError()
                    },
                    label = { Text("Full Name (Required)") },
                    leadingIcon = { Icon(Icons.Default.Person, contentDescription = null) },
                    modifier = Modifier
                        .fillMaxWidth()
                        .testTag("fullname_input"),
                    shape = RoundedCornerShape(12.dp),
                    singleLine = true
                )

                Spacer(modifier = Modifier.height(14.dp))

                OutlinedTextField(
                    value = statusBio,
                    onValueChange = { statusBio = it },
                    label = { Text("About / Status Bio") },
                    leadingIcon = { Icon(Icons.Default.Info, contentDescription = null) },
                    modifier = Modifier.fillMaxWidth(),
                    shape = RoundedCornerShape(12.dp),
                    maxLines = 2
                )

                if (authError != null) {
                    Spacer(modifier = Modifier.height(12.dp))
                    Text(
                        text = authError ?: "",
                        color = MaterialTheme.colorScheme.error,
                        fontSize = 13.sp,
                        fontWeight = FontWeight.Medium
                    )
                }
            }

            Spacer(modifier = Modifier.height(26.dp))

            Button(
                onClick = {
                    viewModel.saveProfileAndContinueToBackup(
                        fullName = fullName,
                        statusBio = statusBio,
                        photoUri = photoUri
                    )
                },
                enabled = !isBusy,
                modifier = Modifier
                    .fillMaxWidth()
                    .height(52.dp)
                    .testTag("btn_submit_profile"),
                colors = ButtonDefaults.buttonColors(containerColor = RabtaGreenPrimary),
                shape = RoundedCornerShape(12.dp)
            ) {
                if (isBusy) {
                    CircularProgressIndicator(
                        modifier = Modifier.size(22.dp),
                        strokeWidth = 2.dp,
                        color = Color.White
                    )
                } else {
                    Text(
                        text = "Continue",
                        fontSize = 16.sp,
                        fontWeight = FontWeight.Bold,
                        color = Color.White
                    )
                }
            }
        }
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun OnboardingBackupScreen(viewModel: RabtaViewModel, language: AppLanguage) {
    BackHandler { viewModel.completeOnboardingBackupStep(backupConfigured = false) }
    val context = LocalContext.current
    val backupStatus by viewModel.repository.backupStatus.collectAsState()
    val isBackingUp by viewModel.repository.isBackingUp.collectAsState()
    val feedback by viewModel.backupFeedback.collectAsState()
    val isBusy by viewModel.isAuthBusy.collectAsState()

    val prefs by viewModel.repository.userPreferences.collectAsState()

    var backupEmail by remember(prefs.backupEmail) {
        mutableStateOf(prefs.backupEmail.ifBlank { viewModel.regEmail.value })
    }
    var passphrase by remember { mutableStateOf("") }
    var backupDone by remember { mutableStateOf(false) }

    LaunchedEffect(feedback) {
        if (feedback != null) {
            if (feedback!!.contains("saved", ignoreCase = true) || feedback!!.contains("restored", ignoreCase = true)) {
                backupDone = true
            }
        }
    }

    Scaffold(
        topBar = {
            TopAppBar(
                title = { Text("Backup & Restore (Optional)") },
                colors = TopAppBarDefaults.topAppBarColors(
                    containerColor = RabtaGreenPrimary,
                    titleContentColor = Color.White
                )
            )
        }
    ) { padding ->
        Box(
            modifier = Modifier
                .fillMaxSize()
                .padding(padding),
            contentAlignment = Alignment.TopCenter
        ) {
        Column(
            modifier = Modifier
                .widthIn(max = 520.dp)
                .fillMaxSize()
                .navigationBarsPadding()
                .imePadding()
                .verticalScroll(rememberScrollState())
                .padding(24.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.SpaceBetween
        ) {
            Column(horizontalAlignment = Alignment.CenterHorizontally) {
                Box(
                    modifier = Modifier
                        .size(88.dp)
                        .clip(CircleShape)
                        .background(RabtaGreenPrimary.copy(alpha = 0.12f))
                        .border(2.dp, RabtaGold, CircleShape),
                    contentAlignment = Alignment.Center
                ) {
                    Icon(
                        imageVector = Icons.Outlined.CloudUpload,
                        contentDescription = "Encrypted Backup",
                        tint = RabtaGreenPrimary,
                        modifier = Modifier.size(42.dp)
                    )
                }

                Spacer(modifier = Modifier.height(18.dp))

                Text(
                    text = "Encrypted Chat Backup",
                    fontSize = 22.sp,
                    fontWeight = FontWeight.Bold,
                    color = RabtaGreenPrimary
                )

                Spacer(modifier = Modifier.height(8.dp))

                Text(
                    text = "Optionally add a Backup Email ID (no email password required; email verification is coming soon, so it is saved unverified) and encrypt your .rabtabak vault with your own passphrase, or skip and set it up later in Settings.",
                    textAlign = TextAlign.Center,
                    fontSize = 14.sp,
                    lineHeight = 20.sp,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )

                Spacer(modifier = Modifier.height(20.dp))

                Card(
                    shape = RoundedCornerShape(16.dp),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Column(modifier = Modifier.padding(16.dp)) {
                        Text(
                            text = backupStatus,
                            fontSize = 13.sp,
                            fontWeight = FontWeight.Medium,
                            color = RabtaGreenSecondary
                        )

                        Spacer(modifier = Modifier.height(12.dp))

                        OutlinedTextField(
                            value = backupEmail,
                            onValueChange = { backupEmail = it },
                            label = { Text("Backup Email ID (Optional)") },
                            placeholder = { Text("name@example.com") },
                            leadingIcon = { Icon(Icons.Default.Email, contentDescription = null) },
                            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Email),
                            singleLine = true,
                            modifier = Modifier
                                .fillMaxWidth()
                                .testTag("onboarding_backup_email_input"),
                            shape = RoundedCornerShape(12.dp)
                        )

                        Spacer(modifier = Modifier.height(10.dp))

                        OutlinedTextField(
                            value = passphrase,
                            onValueChange = { passphrase = it },
                            label = { Text("Backup Vault Passphrase (min 6 chars)") },
                            visualTransformation = PasswordVisualTransformation(),
                            singleLine = true,
                            modifier = Modifier
                                .fillMaxWidth()
                                .testTag("onboarding_backup_passphrase_input"),
                            shape = RoundedCornerShape(12.dp)
                        )

                        if (isBackingUp) {
                            Spacer(modifier = Modifier.height(10.dp))
                            LinearProgressIndicator(
                                modifier = Modifier.fillMaxWidth(),
                                color = RabtaGreenPrimary
                            )
                        }

                        if (feedback != null) {
                            Spacer(modifier = Modifier.height(10.dp))
                            Text(
                                text = feedback ?: "",
                                fontSize = 13.sp,
                                fontWeight = FontWeight.SemiBold,
                                color = RabtaGreenPrimary
                            )
                        }

                        Spacer(modifier = Modifier.height(14.dp))

                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.spacedBy(10.dp)
                        ) {
                            Button(
                                onClick = {
                                    val cleanEmail = backupEmail.trim()
                                    if (cleanEmail.isNotBlank() && !android.util.Patterns.EMAIL_ADDRESS.matcher(cleanEmail).matches()) {
                                        android.widget.Toast.makeText(
                                            context,
                                            "Enter a valid Backup Email ID or leave blank",
                                            android.widget.Toast.LENGTH_SHORT
                                        ).show()
                                    } else if (passphrase.trim().length >= 6) {
                                        viewModel.clearBackupFeedback()
                                        viewModel.createEncryptedBackup(passphrase, backupEmail = cleanEmail)
                                    } else {
                                        android.widget.Toast.makeText(
                                            context,
                                            "Enter at least 6 characters for encryption key",
                                            android.widget.Toast.LENGTH_SHORT
                                        ).show()
                                    }
                                },
                                enabled = !isBackingUp && !isBusy,
                                colors = ButtonDefaults.buttonColors(containerColor = RabtaGreenPrimary),
                                modifier = Modifier
                                    .weight(1f)
                                    .testTag("btn_onboarding_backup_create")
                            ) {
                                Text("Back Up Now")
                            }

                            OutlinedButton(
                                onClick = {
                                    if (passphrase.trim().length >= 6) {
                                        viewModel.clearBackupFeedback()
                                        viewModel.restoreEncryptedBackup(passphrase)
                                    } else {
                                        android.widget.Toast.makeText(
                                            context,
                                            "Enter your backup passphrase to restore",
                                            android.widget.Toast.LENGTH_SHORT
                                        ).show()
                                    }
                                },
                                enabled = !isBackingUp && !isBusy,
                                modifier = Modifier
                                    .weight(1f)
                                    .testTag("btn_onboarding_backup_restore")
                            ) {
                                Text("Restore")
                            }
                        }
                    }
                }
            }

            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(top = 24.dp),
                verticalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                Button(
                    onClick = {
                        val cleanEmail = backupEmail.trim()
                        if (cleanEmail.isNotBlank() && !android.util.Patterns.EMAIL_ADDRESS.matcher(cleanEmail).matches()) {
                            android.widget.Toast.makeText(
                                context,
                                "Enter a valid Backup Email ID or leave blank",
                                android.widget.Toast.LENGTH_SHORT
                            ).show()
                        } else {
                            viewModel.completeOnboardingBackupStep(
                                backupConfigured = backupDone || cleanEmail.isNotBlank(),
                                backupEmail = cleanEmail
                            )
                        }
                    },
                    enabled = !isBusy,
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(52.dp)
                        .testTag("btn_finish_backup_onboarding"),
                    colors = ButtonDefaults.buttonColors(containerColor = RabtaGreenPrimary),
                    shape = RoundedCornerShape(12.dp)
                ) {
                    Text(
                        text = if (backupDone) "Continue to Rabta Chats" else "Done • Enter Rabta",
                        fontSize = 16.sp,
                        fontWeight = FontWeight.Bold,
                        color = Color.White
                    )
                }

                TextButton(
                    onClick = { viewModel.completeOnboardingBackupStep(backupConfigured = false) },
                    enabled = !isBusy,
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(48.dp)
                        .testTag("btn_skip_backup_onboarding")
                ) {
                    Text(
                        text = "Skip for Now",
                        fontSize = 15.sp,
                        fontWeight = FontWeight.SemiBold,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
            }
        }
        }
    }
}

@Composable
fun PendingApprovalScreen(viewModel: RabtaViewModel, language: AppLanguage) {
    val context = LocalContext.current
    val credentialManager = remember(context) { CredentialManager.create(context) }
    BackHandler { viewModel.signOutUser(credentialManager) }

    Scaffold(
        containerColor = MaterialTheme.colorScheme.background
    ) { padding ->
        Box(
            modifier = Modifier
                .fillMaxSize()
                .padding(padding),
            contentAlignment = Alignment.TopCenter
        ) {
        Column(
            modifier = Modifier
                .widthIn(max = 520.dp)
                .fillMaxSize()
                .navigationBarsPadding()
                .verticalScroll(rememberScrollState())
                .padding(24.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.SpaceBetween
        ) {
            Column(horizontalAlignment = Alignment.CenterHorizontally) {
                Spacer(modifier = Modifier.height(20.dp))

                Box(
                    modifier = Modifier
                        .size(96.dp)
                        .clip(CircleShape)
                        .background(RabtaGold.copy(alpha = 0.15f))
                        .border(2.dp, RabtaGold, CircleShape),
                    contentAlignment = Alignment.Center
                ) {
                    Icon(
                        imageVector = Icons.Outlined.HourglassTop,
                        contentDescription = "Pending",
                        tint = RabtaGold,
                        modifier = Modifier.size(48.dp)
                    )
                }

                Spacer(modifier = Modifier.height(24.dp))

                Text(
                    text = RabtaStrings.get("pending_approval", language),
                    fontSize = 22.sp,
                    fontWeight = FontWeight.Bold,
                    color = RabtaGreenPrimary,
                    textAlign = TextAlign.Center
                )

                Spacer(modifier = Modifier.height(12.dp))

                Text(
                    text = RabtaStrings.get("pending_approval_desc", language),
                    fontSize = 14.sp,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    textAlign = TextAlign.Center,
                    lineHeight = 22.sp
                )
            }

            Column(
                modifier = Modifier.fillMaxWidth(),
                verticalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                OutlinedButton(
                    onClick = { viewModel.signOutUser(credentialManager) },
                    modifier = Modifier.fillMaxWidth().height(50.dp),
                    shape = RoundedCornerShape(12.dp)
                ) {
                    Text("Sign Out", color = RabtaGreenPrimary)
                }
            }
        }
        }
    }
}
