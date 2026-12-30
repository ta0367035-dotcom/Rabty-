package com.example.data

import com.example.data.local.*
import com.example.model.*

internal fun ConversationEntity.toModel(): Conversation = Conversation(
    id = id,
    title = title,
    avatarUrl = avatarUrl,
    type = runCatching { ConversationType.valueOf(type) }.getOrDefault(ConversationType.DIRECT),
    lastMessage = lastMessage,
    lastMessageTime = lastMessageTime,
    unreadCount = unreadCount,
    isPinned = isPinned,
    isFavorite = isFavorite,
    isArchived = isArchived,
    isMuted = isMuted,
    isOnline = isOnline,
    recipientPhone = recipientPhone,
    groupMembersCount = groupMembersCount,
    isAiBot = isAiBot,
    disappearingSeconds = disappearingSeconds,
    encryptionProtocol = encryptionProtocol,
    draftText = draftText,
    draftUpdatedAtEpoch = draftUpdatedAtEpoch,
    participantUidsCsv = participantUidsCsv,
    remoteSyncedAtEpoch = remoteSyncedAtEpoch
)

internal fun Conversation.toEntity(): ConversationEntity = ConversationEntity(
    id = id,
    title = title,
    avatarUrl = avatarUrl,
    type = type.name,
    lastMessage = lastMessage,
    lastMessageTime = lastMessageTime,
    lastMessageEpoch = System.currentTimeMillis(),
    unreadCount = unreadCount,
    isPinned = isPinned,
    isFavorite = isFavorite,
    isArchived = isArchived,
    isMuted = isMuted,
    isOnline = isOnline,
    recipientPhone = recipientPhone,
    groupMembersCount = groupMembersCount,
    isAiBot = isAiBot,
    disappearingSeconds = disappearingSeconds,
    encryptionProtocol = encryptionProtocol,
    draftText = draftText,
    draftUpdatedAtEpoch = draftUpdatedAtEpoch,
    participantUidsCsv = participantUidsCsv,
    remoteSyncedAtEpoch = remoteSyncedAtEpoch
)

internal fun MessageEntity.toModel(): ChatMessage = ChatMessage(
    id = messageId,
    chatId = chatId,
    senderId = senderId,
    senderName = senderName,
    content = content,
    timestamp = timestamp,
    timestampEpoch = timestampEpoch,
    type = runCatching { MessageType.valueOf(type) }.getOrDefault(MessageType.TEXT),
    status = runCatching { MessageStatus.valueOf(status) }.getOrDefault(MessageStatus.READ),
    isFromMe = isFromMe,
    mediaUrl = mediaUrl,
    voiceDurationSeconds = voiceDurationSeconds,
    isStarred = isStarred,
    isPinned = isPinned,
    reaction = reaction,
    replyToMessageId = replyToMessageId,
    replyToSnippet = replyToSnippet,
    transcription = transcription,
    encryptedPayloadJson = encryptedPayloadJson,
    isPendingSync = isPendingSync,
    expiresAtEpoch = expiresAtEpoch,
    editedAtEpoch = editedAtEpoch,
    mediaMimeType = mediaMimeType,
    mediaSizeBytes = mediaSizeBytes,
    receiverId = receiverId,
    cloudSyncedAtEpoch = cloudSyncedAtEpoch
)

internal fun ChatMessage.toEntity(): MessageEntity = MessageEntity(
    messageId = id,
    chatId = chatId,
    senderId = senderId,
    senderName = senderName,
    content = content,
    encryptedPayloadJson = encryptedPayloadJson,
    timestamp = timestamp,
    timestampEpoch = timestampEpoch,
    type = type.name,
    status = status.name,
    isFromMe = isFromMe,
    mediaUrl = mediaUrl,
    voiceDurationSeconds = voiceDurationSeconds,
    isStarred = isStarred,
    isPinned = isPinned,
    reaction = reaction,
    replyToMessageId = replyToMessageId,
    replyToSnippet = replyToSnippet,
    transcription = transcription,
    isPendingSync = isPendingSync,
    expiresAtEpoch = expiresAtEpoch,
    editedAtEpoch = editedAtEpoch,
    mediaMimeType = mediaMimeType,
    mediaSizeBytes = mediaSizeBytes,
    receiverId = receiverId,
    cloudSyncedAtEpoch = cloudSyncedAtEpoch
)

internal fun ContactEntity.toModel(): ContactItem = ContactItem(
    id = id,
    name = name,
    phoneNumber = phoneNumber,
    countryName = countryName,
    countryFlag = countryFlag,
    statusBio = statusBio,
    isBlocked = isBlocked,
    isRegisteredOnRabta = isRegisteredOnRabta
)

internal fun ManagedUserEntity.toModel(): RabtaUser = RabtaUser(
    id = id,
    name = name,
    phoneNumber = phoneNumber,
    country = Country(countryName, countryDialCode, countryFlag, countryCode),
    email = email,
    accountStatus = runCatching { AccountStatus.valueOf(accountStatus) }.getOrDefault(AccountStatus.APPROVAL_PENDING),
    registrationDate = registrationDate
)

internal fun SupportTicketEntity.toModel(): SupportTicket = SupportTicket(
    id = id,
    fullName = fullName,
    email = email,
    phone = phone,
    category = runCatching { TicketCategory.valueOf(category) }.getOrDefault(TicketCategory.OTHER),
    subject = subject,
    description = description,
    status = runCatching { TicketStatus.valueOf(status) }.getOrDefault(TicketStatus.SUBMITTED),
    createdAt = createdAt,
    adminResponse = adminResponse
)

internal fun SupportTicket.toEntity(): SupportTicketEntity = SupportTicketEntity(
    id = id,
    fullName = fullName,
    email = email,
    phone = phone,
    category = category.name,
    subject = subject,
    description = description,
    status = status.name,
    createdAt = createdAt,
    adminResponse = adminResponse
)

internal fun CallRecordEntity.toModel(): CallRecord = CallRecord(
    id = id,
    contactName = contactName,
    contactPhone = contactPhone,
    type = runCatching { CallType.valueOf(type) }.getOrDefault(CallType.AUDIO),
    direction = runCatching { CallDirection.valueOf(direction) }.getOrDefault(CallDirection.OUTGOING),
    timestamp = timestamp,
    durationSeconds = durationSeconds,
    simSlotUsed = simSlotUsed
)

internal fun CallRecord.toEntity(): CallRecordEntity = CallRecordEntity(
    id = id,
    contactName = contactName,
    contactPhone = contactPhone,
    type = type.name,
    direction = direction.name,
    timestamp = timestamp,
    timestampEpoch = System.currentTimeMillis(),
    durationSeconds = durationSeconds,
    simSlotUsed = simSlotUsed
)

internal fun StatusUpdateEntity.toModel(): StatusUpdate = StatusUpdate(
    id = id,
    userId = userId,
    userName = userName,
    textContent = textContent,
    mediaUrl = mediaUrl,
    timestamp = timestamp,
    createdAtEpoch = createdAtEpoch,
    isViewed = isViewed,
    viewCount = viewCount,
    viewers = viewersCsv.split("\n").map { it.trim() }.filter { it.isNotBlank() },
    userAvatar = userAvatar,
    backgroundHex = backgroundHex
)

internal fun StatusUpdate.toEntity(): StatusUpdateEntity = StatusUpdateEntity(
    id = id,
    userId = userId,
    userName = userName,
    textContent = textContent,
    mediaUrl = mediaUrl,
    timestamp = timestamp,
    createdAtEpoch = createdAtEpoch,
    isViewed = isViewed,
    viewCount = viewCount,
    backgroundHex = backgroundHex,
    userAvatar = userAvatar,
    viewersCsv = viewers.joinToString("\n")
)
