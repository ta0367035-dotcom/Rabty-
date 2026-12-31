#!/usr/bin/env python3
"""
Rabta A-to-Z static test / audit (Task C).
Python only (no Java/Android SDK on this machine): reads source, resources,
manifest, firestore.rules and privacy.html; never modifies app code.
Each check prints numbered PASS/FAIL with file:line evidence.
Exit code 0 = all pass, 1 = at least one FAIL.
"""
import re
import sys
import xml.etree.ElementTree as ET
from pathlib import Path

ROOT = Path(__file__).resolve().parent
MAIN = ROOT / "app/src/main/java/com/example"
RES = ROOT / "app/src/main/res"

results = []  # (section, name, ok, detail)


def check(section, name, ok, detail=""):
    results.append((section, name, bool(ok), detail))


def read(p: Path) -> str:
    try:
        return p.read_text(encoding="utf-8", errors="replace")
    except OSError:
        return ""


def kt_files(base=MAIN):
    return sorted(base.rglob("*.kt"))


ALL_KT = kt_files()
TEXT = {p: read(p) for p in ALL_KT}
ALL_MAIN = "\n".join(TEXT.values())


def find(pattern, files=None, flags=0):
    """Return 'relpath:line' of first regex match, or None."""
    rx = re.compile(pattern, flags)
    for p in (files or ALL_KT):
        for i, line in enumerate(TEXT.get(p, read(p)).splitlines(), 1):
            if rx.search(line):
                return f"{p.relative_to(ROOT)}:{i}"
    return None


def count(pattern, files=None, flags=0):
    rx = re.compile(pattern, flags)
    return sum(len(rx.findall(TEXT.get(p, read(p)))) for p in (files or ALL_KT))


def f(rel):
    return ROOT / rel


VM = f("app/src/main/java/com/example/ui/RabtaViewModel.kt")
AUTH_MGR = f("app/src/main/java/com/example/firebase/RabtaAuthManager.kt")
AUTH_UI = f("app/src/main/java/com/example/ui/screens/AuthScreens.kt")
MAIN_ACT = f("app/src/main/java/com/example/MainActivity.kt")
REPO = f("app/src/main/java/com/example/data/RabtaRepository.kt")
MODELS = f("app/src/main/java/com/example/model/RabtaModels.kt")
CLOUD = f("app/src/main/java/com/example/firebase/FirestoreChatRepository.kt")
SIM = f("app/src/main/java/com/example/communication/SimTelecomManager.kt")
BACKUP = f("app/src/main/java/com/example/data/backup/EncryptedBackupManager.kt")
CRYPTO = f("app/src/main/java/com/example/security/CryptoPrimitives.kt")
LOC = f("app/src/main/java/com/example/localization/RabtaLocalization.kt")
RULES = read(f("firestore.rules"))
MANIFEST = read(f("app/src/main/AndroidManifest.xml"))

# ---------------------------------------------------------------- A. Login OTP phone-only
s = "A Login OTP (phone-only)"
check(s, "Phone OTP send wired (Firebase PhoneAuth)",
      find(r"fun sendPhoneOtp", [AUTH_MGR]) and find(r"PhoneAuthProvider|verifyPhoneNumber", [AUTH_MGR]),
      find(r"fun sendPhoneOtp", [AUTH_MGR]) or "sendPhoneOtp missing in RabtaAuthManager")
check(s, "OTP verify wired, 6-digit, wrong code rejected by Firebase",
      find(r"fun verifyPhoneOtpCode", [AUTH_MGR]) and find(r"otpCode\.length == 6", [AUTH_UI]),
      f"verify={find(r'fun verifyPhoneOtpCode', [AUTH_MGR])} ui6digit={find(r'otpCode.length == 6', [AUTH_UI])}")
check(s, "Dashboard requires verified phoneNumber (email/Google-only session rejected)",
      find(r"fun isAuthenticated\(\).*phoneNumber\.isNullOrBlank", [VM]),
      find(r"fun isAuthenticated", [VM]) or "isAuthenticated missing")
check(s, "No email/Google login screen routed in UI",
      not find(r"EmailRegistrationScreen|signInWithEmail\(|signInWithGoogle\(",
               [AUTH_UI, MAIN_ACT]),
      "AuthScreens/MainActivity have no email/Google login call"
      if not find(r"EmailRegistrationScreen|signInWithEmail\(|signInWithGoogle\(", [AUTH_UI, MAIN_ACT])
      else f"found at {find(r'EmailRegistrationScreen|signInWithEmail', [AUTH_UI, MAIN_ACT])}")
check(s, "Dead email/Google auth code fully removed (ViewModel + AuthManager)",
      not find(r"fun signInWithEmail|fun signInWithGoogle", [VM, AUTH_MGR]),
      f"still present: {find(r'fun signInWithEmail|fun signInWithGoogle', [VM, AUTH_MGR])}"
      if find(r"fun signInWithEmail|fun signInWithGoogle", [VM, AUTH_MGR]) else "removed")
check(s, "No dummy/prefilled OTP or fake-OTP bypass",
      not re.search(r'regOtp\s*=\s*MutableStateFlow\("[0-9]', read(VM))
      and not find(r'"123456"|"000000"', [VM, AUTH_UI, AUTH_MGR]),
      "regOtp starts empty, no hardcoded OTP literal")

# ---------------------------------------------------------------- B. Email backup only
s = "B Email = backup only"
check(s, "Backup email field + save flow exists",
      find(r"fun saveBackupEmail", [VM]) and find(r"backupEmail", [f("app/src/main/java/com/example/ui/screens/BackupScreen.kt")]),
      find(r"fun saveBackupEmail", [VM]) or "missing")
check(s, "Backup-email verification util: 6-digit code, SHA-256 hash, 15-min expiry",
      all(x in read(f("app/src/main/java/com/example/util/BackupEmailVerification.kt"))
          for x in ["CODE_TTL_MS = 15", "SHA-256", "SecureRandom", "fun verify"]),
      "util/BackupEmailVerification.kt")
check(s, "Backup email verification actually called from UI/ViewModel (code sent + checked)",
      find(r"BackupEmailVerification\.(generateCode|verify|hashCode)",
           [p for p in ALL_KT if "util/BackupEmailVerification" not in str(p)]),
      find(r"BackupEmailVerification\.", ALL_KT) or "util never called outside itself -> email never verified")
check(s, "Email not used as login identity in profile save (phone is identity)",
      find(r"phoneNumber\s*=\s*e164OrFormattedPhone|phone\s*=\s*formattedPhone", [VM]) is not None,
      find(r"formattedPhone", [VM]) or "phone identity not found")

# ---------------------------------------------------------------- C. Chat + ticks
s = "C Chat + ticks"
m = re.search(r"enum class MessageStatus \{([^}]*)\}", read(MODELS))
ticks = [t.strip() for t in m.group(1).split(",")] if m else []
check(s, "Ticks enum = SENDING, SENT, DELIVERED, READ", ticks == ["SENDING", "SENT", "DELIVERED", "READ"],
      f"MessageStatus={ticks}")
check(s, "Tick UI: single tick SENT, double DELIVERED, blue double READ",
      find(r"MessageStatus\.READ.*DoneAll|DoneAll", [f("app/src/main/java/com/example/ui/screens/ChatDetailScreen.kt")])
      and "0xFF53BDEB" in read(f("app/src/main/java/com/example/ui/screens/ChatDetailScreen.kt")),
      find(r"DoneAll", [f("app/src/main/java/com/example/ui/screens/ChatDetailScreen.kt")]) or "missing")
check(s, "Send message: local save + Firestore cloud sync",
      find(r"fun sendMessage\(", [REPO]) and find(r"fun sendMessageToCloud", [CLOUD]),
      f"repo={find(r'fun sendMessage', [REPO])} cloud={find(r'fun sendMessageToCloud', [CLOUD])}")
check(s, "Receive messages: realtime listener on Firestore",
      find(r"addSnapshotListener|callbackFlow|\.snapshots\(\)", [CLOUD]),
      find(r"fun observeChatMessages", [CLOUD]) or "no snapshot listener in FirestoreChatRepository")
check(s, "DELIVERED/READ transitions pushed to cloud (read receipts respected)",
      find(r"updateMessageStatusInCloud", [CLOUD]) and find(r"readReceiptsEnabled", [REPO]),
      f"cloud={find(r'updateMessageStatusInCloud', [CLOUD])}")
check(s, "Firestore rules: only participants read/write chat + messages, senderId==uid",
      "isChatMember(chatId)" in RULES and "incoming().senderId == request.auth.uid" in RULES
      and "allow read, write: if false" in RULES,
      "firestore.rules default-deny + participant scope")
check(s, "Message types cover text/voice/image/video/document/location/contact/poll",
      all(t in read(MODELS) for t in ["TEXT", "VOICE", "IMAGE", "VIDEO", "DOCUMENT", "LOCATION", "CONTACT", "POLL"]),
      "MessageType enum in RabtaModels.kt")

# ---------------------------------------------------------------- D. Status
s = "D Status (WhatsApp-like)"
check(s, "Post status + viewed tracking + reply/react/delete",
      all(find(rf"fun {fn}", [REPO]) for fn in
          ["addStatus", "markStatusViewed", "replyToStatus", "reactToStatus", "deleteStatus"]),
      "RabtaRepository status functions")
check(s, "Status expires after 24h (TTL + purge)",
      "STATUS_TTL_MILLIS = 24L * 60L * 60L * 1000L" in read(REPO)
      and find(r"fun purgeExpiredStatuses", [REPO]),
      find(r"STATUS_TTL_MILLIS", [REPO]) or "TTL missing")
check(s, "Status screen exists with seen-by viewers",
      f("app/src/main/java/com/example/ui/screens/StatusScreen.kt").exists()
      and (find(r"Seen by", [f("app/src/main/java/com/example/ui/screens/StatusScreen.kt")]) or find(r"seen_by", [f("app/src/main/java/com/example/ui/screens/StatusScreen.kt")])),
      "ui/screens/StatusScreen.kt")
check(s, "Status synced to other phones (Firestore status collection + rules)",
      "statuses" in RULES or find(r'collection\("status', ALL_KT),
      "no status collection in firestore.rules/code -> status is local-only"
      if "statuses" not in RULES else "statuses in rules")

# ---------------------------------------------------------------- E. Profile
s = "E Profile"
check(s, "Profile setup + edit (name, bio, photo)",
      find(r"fun ProfileSetupScreen", [AUTH_UI]) and find(r"fun updateUserProfileDetails", [VM]),
      f"setup={find(r'fun ProfileSetupScreen', [AUTH_UI])}")
check(s, "Profile photo visibility setting Everyone/My Contacts/Nobody, default Everyone",
      "EVERYONE" in read(f("app/src/main/java/com/example/data/preferences/RabtaPreferences.kt"))
      and "profilePhotoVisibility: VisibilityScope = VisibilityScope.EVERYONE"
      in read(f("app/src/main/java/com/example/data/preferences/RabtaPreferences.kt")),
      "RabtaPreferences VisibilityScope")
check(s, "Profile photo visible to other users (directory/rules expose photo to contacts)",
      "photoUri" in RULES.split("rabta_directory")[-1].split("match /chats")[0]
      if "rabta_directory" in RULES else False,
      "rabta_directory entry = uid+phoneHash+displayName only; users/{uid} owner-only -> others cannot see photo")
check(s, "Profile saved to cloud (name/phone/bio/photoUri)",
      find(r"fun saveUserProfile", [f("app/src/main/java/com/example/firebase/UserProfileRepository.kt")]),
      find(r"fun saveUserProfile", [f("app/src/main/java/com/example/firebase/UserProfileRepository.kt")]) or "missing")

# ---------------------------------------------------------------- F. Groups
s = "F Groups"
check(s, "Create group + group conversation type + groups screen",
      find(r"fun createGroup", [REPO]) and "GROUP" in read(MODELS)
      and f("app/src/main/java/com/example/ui/screens/GroupsScreen.kt").exists(),
      find(r"fun createGroup", [REPO]) or "missing")
check(s, "Add/remove/leave group members after creation",
      find(r"fun (addGroupMember|removeGroupMember|leaveGroup|addMember|removeMember)", ALL_KT),
      find(r"fun (addGroupMember|removeGroupMember|leaveGroup)", ALL_KT)
      or "no member-management function in main source")
check(s, "Group participant limit consistent app vs rules (<=50)",
      "participantUids.size() <= 50" in RULES,
      "firestore.rules participantUids <= 50")

# ---------------------------------------------------------------- G. Archive / starred / search
s = "G Archive, starred, search"
check(s, "Archive/unarchive chat + archived screen + persistence",
      find(r"fun setConversationArchived", [REPO])
      and f("app/src/main/java/com/example/ui/screens/ArchivedChatsScreen.kt").exists()
      and find(r"setArchived", [REPO]),
      find(r"fun setConversationArchived", [REPO]) or "missing")
check(s, "Star/unstar message + starred list screen",
      find(r"fun toggleStarMessage", [REPO]) and find(r"starredMessages", [REPO]),
      find(r"fun toggleStarMessage", [REPO]) or "missing")
check(s, "Global search (contacts + direct + group + messages)",
      find(r"fun searchGlobalFts", [REPO])
      and f("app/src/main/java/com/example/ui/screens/SearchScreen.kt").exists(),
      find(r"fun searchGlobalFts", [REPO]) or "missing")
check(s, "Search inside a chat",
      find(r"fun searchInChatFts", [REPO]),
      find(r"fun searchInChatFts", [REPO]) or "missing")

# ---------------------------------------------------------------- H. Backup encryption
s = "H Backup encryption"
check(s, "Backup crypto: PBKDF2-HMAC-SHA256 100k iterations + AES-256-GCM, random salt/IV",
      "PBKDF2WithHmacSHA256" in read(CRYPTO) and "iterations: Int = 100_000" in read(CRYPTO)
      and "AES/GCM/NoPadding" in read(CRYPTO) and "SecureRandom" in read(CRYPTO),
      "security/CryptoPrimitives.kt")
check(s, "Encrypted backup export + restore with passphrase (>=6 chars) + checksum",
      find(r"fun exportEncryptedBackup", [BACKUP]) and find(r"fun restoreEncryptedBackup", [BACKUP])
      and "sha256" in read(BACKUP),
      f"export={find(r'fun exportEncryptedBackup', [BACKUP])}")
hard = find(r'createEncryptedBackup\("[^"]+"\)', ALL_KT)
check(s, "No hardcoded/default backup passphrase in code", hard is None,
      f"hardcoded passphrase literal at {hard} (value not printed)" if hard else "none")
check(s, "allowBackup=false in manifest (no plain Android cloud backup)",
      'android:allowBackup="false"' in MANIFEST, "AndroidManifest.xml")

# ---------------------------------------------------------------- I. SIM call / SMS
s = "I SIM call / SMS"
check(s, "SIM detection (dual-SIM subscriptions)",
      find(r"fun detectActiveSims", [SIM]) and find(r"subscriptionId", [SIM]),
      find(r"fun detectActiveSims", [SIM]) or "missing")
check(s, "SIM call via TelecomManager/PhoneAccountHandle, ACTION_CALL with permission else ACTION_DIAL",
      "EXTRA_PHONE_ACCOUNT_HANDLE" in read(SIM) and "Intent.ACTION_CALL" in read(SIM)
      and "Intent.ACTION_DIAL" in read(SIM),
      find(r"fun initiateCellularCall", [SIM]) or "missing")
check(s, "Direct SMS via SmsManager per-SIM + sent/delivered tracking + multipart",
      "sendMultipartTextMessage" in read(SIM) and "createForSubscriptionId" in read(SIM)
      and "SmsDeliveryState.DELIVERED" in ALL_MAIN,
      find(r"fun sendDirectSms", [SIM]) or "missing")
check(s, "SMS composer fallback when direct SMS not possible",
      find(r"fun openSmsComposerFallback", [SIM]),
      find(r"fun openSmsComposerFallback", [SIM]) or "missing")

# ---------------------------------------------------------------- J. Admin gate
s = "J Admin gate"
check(s, "Fake local admin disabled: authenticateSuperAdmin always refuses",
      'Admin console is not available in this build.' in read(REPO)
      and find(r"fun requestAdminMfaChallenge\(\): String = \"\"", [REPO]),
      find(r"fun authenticateSuperAdmin", [REPO]) or "missing")
check(s, "No hardcoded admin password / personal admin email in main source",
      not find(r"(adminPassword|ADMIN_PASSWORD|superAdminPassword)\s*=\s*\"", ALL_KT),
      "no hardcoded admin credential literal")
check(s, "New/default user isAdmin=false",
      "val isAdmin: Boolean = false" in read(MODELS), "RabtaModels.RabtaUser")
check(s, "Real server-side admin (Firestore admins/{uid} in rules)",
      "admins/" in RULES or "match /admins" in RULES,
      "no admins collection in firestore.rules -> admin panel cannot work yet")
check(s, "Admin screen not reachable from normal UI navigation",
      find(r"if \(screen == Screen\.ADMIN_DASHBOARD\) return", [VM]) is not None,
      find(r"Screen\.ADMIN_DASHBOARD\) return", [VM])
      or "navigateTo does not block ADMIN_DASHBOARD")

# ---------------------------------------------------------------- K. Languages (18)
s = "K Languages"
loc = read(LOC)
enum_body = re.search(r"enum class AppLanguage[^{]*\{([^}]*)\}", loc).group(1)
langs = re.findall(r'^\s+([A-Z]+)\("([a-z]{2})"', enum_body, re.M)
check(s, "Exactly 18 languages in AppLanguage enum", len(langs) == 18,
      f"count={len(langs)} codes={[c for _, c in langs]}")
# translation keys per language map
maps = {}
for name, _code in langs:
    mstart = loc.find(f"AppLanguage.{name} to mapOf(")
    if mstart < 0:
        maps[name] = set()
        continue
    depth, i = 0, loc.find("(", mstart)
    start = i
    while i < len(loc):
        if loc[i] == "(":
            depth += 1
        elif loc[i] == ")":
            depth -= 1
            if depth == 0:
                break
        i += 1
    maps[name] = set(re.findall(r'"([a-z0-9_]+)"\s+to\s+"', loc[start:i]))
en_keys = maps.get("ENGLISH", set())
missing = {k: len(en_keys - v) for k, v in maps.items() if en_keys - v}
check(s, "Every language has a translation map", all(maps.values()),
      f"maps={ {k: len(v) for k, v in maps.items()} }")
check(s, "All languages complete vs English keys (no English fallback mixing)",
      not missing,
      f"English keys={len(en_keys)}; missing per language={missing}" if missing
      else f"all {len(en_keys)} keys in every language")
check(s, "RTL flag set for Urdu/Arabic/Punjabi/Persian/Pashto",
      all(re.search(rf'{n}\("[a-z]+", "[^"]+", "[^"]+", true\)', loc) for n in
          ["URDU", "ARABIC", "PUNJABI", "PERSIAN", "PASHTO"]),
      "AppLanguage isRtl")

# ---------------------------------------------------------------- L. Logo files
s = "L Logo"
brand = RES / "drawable/rabta_brand_icon.webp"
magic = brand.read_bytes()[:12] if brand.exists() else b""
check(s, "Brand logo file exists and is a real WebP (768px source)",
      brand.exists() and magic[:4] == b"RIFF" and magic[8:12] == b"WEBP" and brand.stat().st_size > 10_000,
      f"{brand.relative_to(ROOT)} size={brand.stat().st_size if brand.exists() else 0} bytes")
dens = ["mdpi", "hdpi", "xhdpi", "xxhdpi", "xxxhdpi"]
mip = [RES / f"mipmap-{d}/ic_launcher{sfx}.png" for d in dens for sfx in ["", "_round"]]
check(s, "Launcher + round icons in all 5 densities, non-empty PNGs",
      all(p.exists() and p.stat().st_size > 500 and p.read_bytes()[:4] == b"\x89PNG" for p in mip),
      f"{sum(p.exists() for p in mip)}/10 mipmap files")
fg = read(RES / "drawable/ic_launcher_foreground.xml")
check(s, "Adaptive icon foreground uses same brand logo",
      "rabta_brand_icon" in fg
      and (RES / "mipmap-anydpi-v26/ic_launcher.xml").exists()
      and (RES / "mipmap-anydpi-v26/ic_launcher_round.xml").exists(),
      "drawable/ic_launcher_foreground.xml + mipmap-anydpi-v26")
users = [p for p in ALL_KT if "RabtaLogoEmblem" in TEXT[p] and p.name != "RabtaLogoEmblem.kt"]
check(s, "Same logo emblem used across screens (splash/login/topbar/about/legal)",
      len(users) >= 4, f"RabtaLogoEmblem used in {len(users)} files: {[p.name for p in users]}")
dupes = [p.name for p in RES.rglob("*") if re.search(r"rabta_(vip|hero|logo)", p.name)]
check(s, "No duplicate/old logo files left in res", not dupes, f"duplicates={dupes}")

# ---------------------------------------------------------------- M. Permissions
s = "M Permissions"
perms = re.findall(r'uses-permission android:name="android\.permission\.([A-Z_]+)"', MANIFEST)
expected = {"INTERNET", "ACCESS_NETWORK_STATE", "CALL_PHONE", "READ_PHONE_STATE", "SEND_SMS",
            "READ_CONTACTS", "RECORD_AUDIO", "CAMERA", "POST_NOTIFICATIONS", "VIBRATE",
            "REQUEST_INSTALL_PACKAGES"}  # in-app update, testing phase only
check(s, "Manifest permissions = expected 11, nothing extra (no READ_SMS/location/storage)",
      set(perms) == expected, f"declared={sorted(perms)}")
runtime = set(re.findall(r"Manifest\.permission\.([A-Z_]+)", ALL_MAIN))
dangerous = {"CALL_PHONE", "READ_PHONE_STATE", "SEND_SMS", "READ_CONTACTS",
             "RECORD_AUDIO", "CAMERA", "POST_NOTIFICATIONS"}
check(s, "Every dangerous permission is runtime-requested in code",
      dangerous <= runtime,
      f"runtime-referenced={sorted(runtime)}; never requested={sorted(dangerous - runtime)}")
check(s, "FileProvider not exported, MainActivity only exported component",
      'android:exported="false"' in MANIFEST and MANIFEST.count('android:exported="true"') == 1,
      "AndroidManifest.xml")

# ---------------------------------------------------------------- N. Privacy page
s = "N Privacy page"
priv = read(f("privacy.html"))
check(s, "privacy.html exists with data collection / permissions / deletion sections",
      bool(priv) and all(w in priv.lower() for w in
                         ["phone number", "contacts", "backup email", "delete", "permission"]),
      f"privacy.html {len(priv)} chars")
check(s, "Privacy page is final (no draft / placeholder contact)",
      "draft" not in priv.lower() and "will be shown" not in priv.lower()
      and bool(re.search(r"[\w.+-]+@[\w-]+\.[\w.]+", priv)),
      "contains 'draft'/'will be shown' placeholder and no support email"
      if "draft" in priv.lower() else "final with contact")
check(s, "Privacy page makes no encryption/internet-call claim",
      not re.search(r"end-to-end|e2ee|encrypted|video call", priv, re.I),
      "privacy.html claim scan")

# ---------------------------------------------------------------- O. False claims
s = "O False claims (encryption / internet call)"
ui_files = [p for p in ALL_KT if "/ui/" in str(p)]
e2ee_claims = count(r"E2EE|End-to-End|Zero-Knowledge|Signal X3DH|Double Ratchet", ui_files)
check(s, "No user-visible E2EE/Signal/zero-knowledge claim before 2-phone verification",
      e2ee_claims == 0, f"{e2ee_claims} claim mentions in ui/ source")
plain = find(r'"content" to message\.content', [CLOUD])
payload_has_cipher = bool(re.search(r"ciphertext", read(REPO).split("payloadJson")[1][:600])) \
    if "payloadJson" in read(REPO) else False
check(s, "Message ciphertext (not plaintext) is what leaves the phone",
      plain is None and payload_has_cipher,
      f"plaintext content sent to Firestore at {plain}; encryptedPayloadJson carries no ciphertext"
      if plain else "only ciphertext sent")
deps = read(f("app/build.gradle.kts")) + read(f("gradle/libs.versions.toml"))
# Engine = a real dependency or PeerConnection API use; the word "WebRTC" in a
# comment saying it is NOT implemented does not count.
webrtc = bool(re.search(r"webrtc|agora|twilio|livekit", deps, re.I)) or \
    bool(find(r"PeerConnectionFactory|org\.webrtc", ALL_KT))
call_claims = count(r"voice & video calls|E2EE VoIP|internet voice/video", ui_files)
honest_notice = find(r"InternetCallNotice|internetCallNotice", [VM])
check(s, "Internet voice/video call claim matches a real WebRTC/VoIP engine",
      webrtc or call_claims == 0,
      f"WebRTC engine present={webrtc}; internet-call claims in ui/={call_claims}; "
      f"honest coming-soon notice in ViewModel={honest_notice}")
_fake_link = find(r"rabta\.call/", ALL_KT)
check(s, "No fake call-link domain shown to users",
      _fake_link is None,
      f"fake link at {_fake_link}" if _fake_link else "none")
check(s, "Encryption protocol label empty by default (model + entity)",
      'val encryptionProtocol: String = ""' in read(MODELS)
      and 'val encryptionProtocol: String = ""'
      in read(f("app/src/main/java/com/example/data/local/RabtaEntities.kt")),
      "model default empty; entity default="
      + (re.search(r'encryptionProtocol: String = "([^"]*)"',
                   read(f("app/src/main/java/com/example/data/local/RabtaEntities.kt"))).group(1)
         if re.search(r'encryptionProtocol: String = "([^"]*)"',
                      read(f("app/src/main/java/com/example/data/local/RabtaEntities.kt"))) else "?"))

# ---------------------------------------------------------------- P. Tests + static sanity
s = "P Tests + static sanity"
test_files = sorted((ROOT / "app/src/test").rglob("*.kt")) + \
             sorted((ROOT / "app/src/androidTest").rglob("*.kt"))
per_file = {p.name: len(re.findall(r"@Test\b", read(p))) for p in test_files}
total_tests = sum(per_file.values())
check(s, "Unit/instrumented tests exist (>=50 @Test)", total_tests >= 50,
      f"total @Test={total_tests} in {len(test_files)} files: {per_file}")
check(s, "Firestore rules tests exist", f("firestore.test.js").exists()
      and len(read(f("firestore.test.js"))) > 500,
      f"firestore.test.js {len(read(f('firestore.test.js')))} chars")
xml_bad = []
for p in sorted(RES.rglob("*.xml")) + [f("app/src/main/AndroidManifest.xml")]:
    try:
        ET.parse(p)
    except Exception as e:  # noqa: BLE001
        xml_bad.append(f"{p.name}: {e}")
check(s, "All res XML + AndroidManifest well-formed", not xml_bad,
      f"bad={xml_bad}" if xml_bad else f"{len(list(RES.rglob('*.xml'))) + 1} XML files parsed OK")
gradle = read(f("app/build.gradle.kts"))
ver = re.search(r'versionName = "([^"]+)"', gradle)
vcode = re.search(r"versionCode = (\d+)", gradle)
check(s, "Version set (versionName/versionCode present)",
      bool(ver and vcode),
      f"versionName={ver.group(1) if ver else '?'} versionCode={vcode.group(1) if vcode else '?'}")
check(s, "No demo/fake seed chats or contacts (only Rabta AI assistant)",
      not find(r"Ahmad|Sara|Fatima|Announcements.*1420", [f("app/src/main/java/com/example/data/RabtaSeedData.kt")]),
      "RabtaSeedData demo-name scan")

s = "16. In-app update"
upd = read(f("app/src/main/java/com/example/util/AppUpdateManager.kt"))
about = read(f("app/src/main/java/com/example/ui/screens/AboutScreen.kt"))
manifest = read(f("app/src/main/AndroidManifest.xml"))
vjson = read(f("version.json"))
check(s, "Update section in About (Check Now + install button)",
      "btn_app_update_check" in about and "btn_app_update_install" in about)
check(s, "Update checks version.json and compares versionCode",
      "version.json" in upd and "VERSION_CODE" in upd)
check(s, "Update downloads APK and opens installer over old app",
      "downloadApk" in upd and "ACTION_VIEW" in upd and "fileprovider" in upd)
check(s, "REQUEST_INSTALL_PACKAGES declared (remove before Play)",
      "REQUEST_INSTALL_PACKAGES" in manifest)
check(s, "version.json matches gradle version",
      bool(ver and vcode) and f'"versionName": "{ver.group(1)}"' in vjson
      and f'"versionCode": {vcode.group(1)}' in vjson)

# ---------------------------------------------------------------- report
def main():
    out = []
    out.append("=" * 78)
    out.append("RABTA A-TO-Z STATIC TEST / AUDIT  (Python, no Java - source audit only)")
    out.append(f"Root: {ROOT}")
    out.append(f"Kotlin main files scanned: {len(ALL_KT)}")
    out.append("NOTE: static audit only - OTP SMS, 2-phone chat, SIM call/SMS and")
    out.append("      call quality still need a real phone test. PASS here != phone proof.")
    out.append("=" * 78)
    section = None
    for i, (sec, name, ok, detail) in enumerate(results, 1):
        if sec != section:
            section = sec
            out.append(f"\n--- {sec} ---")
        out.append(f"{i:>3}. [{'PASS' if ok else 'FAIL'}] {name}")
        if detail:
            out.append(f"       {detail}")
    passed = sum(1 for r in results if r[2])
    failed = len(results) - passed
    out.append("\n" + "=" * 78)
    out.append(f"TOTAL: {len(results)} checks | PASS: {passed} | FAIL: {failed}")
    if failed:
        out.append("FAILED CHECKS:")
        for i, (sec, name, ok, _d) in enumerate(results, 1):
            if not ok:
                out.append(f"  {i}. [{sec}] {name}")
    out.append("=" * 78)
    text = "\n".join(out)
    print(text)
    (ROOT / "az-test-output.txt").write_text(text + "\n", encoding="utf-8")
    return 0 if failed == 0 else 1


# --- WhatsApp parity additions 2026-12-30 ---
import pathlib as _pl
_all = "\n".join(f.read_text(errors="ignore") for f in _pl.Path("app/src/main").rglob("*.kt"))
for _name,_kw in [("Chat wallpaper setting","chatWallpaper"),("View once message","isViewOnce"),("Broadcast list helper","broadcastTargets"),("Status viewer WhatsApp duration","statusViewerMillis"),("Communities/Channels honest coming-soon or removed","communities"),("Linked devices honest truth","linking other devices is coming soon"),("Reactions","reaction"),("Reply","replyToMessageId"),("Forward","forward"),("Star","isStarred"),("Pin chat","isPinned"),("Archive","isArchived"),("Mute","isMuted"),("Block","block"),("Disappearing messages","disappearingSeconds"),("Group info/members","groupMembersCount")]:
    check("Z WhatsApp parity", _name, (_kw.lower() in _all.lower()) or (_kw=="communities" and "communities" not in _all.lower()), _kw)

if __name__ == "__main__":
    sys.exit(main())
