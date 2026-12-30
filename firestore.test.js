const {
  initializeTestEnvironment,
  assertFails,
  assertSucceeds,
} = require("@firebase/rules-unit-testing");
const { test, before, after, beforeEach } = require("node:test");
const fs = require("node:fs");

function pastTs() {
  return new Date(Date.now() - 1000);
}

let testEnv;
const PROJECT_ID = process.env.GCP_PROJECT || "demo-no-project";
const ALICE_UID = "alice_rabta_123";
const BOB_UID = "bob_rabta_456";

const [emulatorHost, emulatorPortStr] = (process.env.FIRESTORE_EMULATOR_HOST || "127.0.0.1:8085").split(":");
const emulatorPort = parseInt(emulatorPortStr, 10);

function validProfilePayload(uid, overrides = {}) {
  return {
    uid,
    displayName: "Tanveer Nazam",
    phoneNumber: "+923001234567",
    countryCode: "PK",
    email: "tanveer@example.com",
    photoUri: "",
    statusBio: "Available on Rabta",
    onboardingCompleted: false,
    backupConfigured: false,
    createdAt: pastTs(),
    updatedAt: pastTs(),
    ...overrides,
  };
}

before(async () => {
  const rules = fs.readFileSync("./firestore.rules", "utf8");
  testEnv = await initializeTestEnvironment({
    projectId: PROJECT_ID,
    firestore: {
      rules,
      host: emulatorHost,
      port: emulatorPort,
    },
  });
});

after(async () => {
  if (testEnv) {
    await testEnv.cleanup();
  }
});

beforeEach(async () => {
  if (testEnv) {
    await testEnv.clearFirestore();
  }
});

test("Unauthenticated user: cannot read or write any user profile", async () => {
  const unauthDb = testEnv.unauthenticatedContext().firestore();
  await assertFails(unauthDb.collection("users").doc(ALICE_UID).get());
  await assertFails(unauthDb.collection("users").get());
  await assertFails(unauthDb.collection("users").doc(ALICE_UID).set(validProfilePayload(ALICE_UID)));
});

test("Authenticated user: can create, read, and update own user profile", async () => {
  const aliceDb = testEnv.authenticatedContext(ALICE_UID).firestore();
  const aliceRef = aliceDb.collection("users").doc(ALICE_UID);

  await assertSucceeds(aliceRef.set(validProfilePayload(ALICE_UID)));
  await assertSucceeds(aliceRef.get());
  await assertSucceeds(
    aliceRef.update({
      displayName: "Tanveer R.",
      onboardingCompleted: true,
      backupConfigured: true,
      updatedAt: pastTs(),
    })
  );
});

test("Authenticated user: cannot read, list, create, or update another user's PII profile", async () => {
  await testEnv.withSecurityRulesDisabled(async (context) => {
    await context.firestore().collection("users").doc(BOB_UID).set({
      uid: BOB_UID,
      displayName: "Bob Khan",
      phoneNumber: "+923210000000",
      countryCode: "PK",
      onboardingCompleted: true,
      backupConfigured: false,
      createdAt: new Date(Date.now() - 10000),
      updatedAt: new Date(Date.now() - 10000),
    });
  });

  const aliceDb = testEnv.authenticatedContext(ALICE_UID).firestore();
  await assertFails(aliceDb.collection("users").doc(BOB_UID).get());
  await assertFails(aliceDb.collection("users").get());
  await assertFails(aliceDb.collection("users").doc(BOB_UID).set(validProfilePayload(ALICE_UID)));
  await assertFails(
    aliceDb.collection("users").doc(BOB_UID).update({
      displayName: "Hijacked",
      updatedAt: pastTs(),
    })
  );
});

test("Shadow update & schema validation: rejects ghost fields, spoofed uid, and invalid displayName", async () => {
  const aliceDb = testEnv.authenticatedContext(ALICE_UID).firestore();
  const aliceRef = aliceDb.collection("users").doc(ALICE_UID);

  // Ghost field on create
  await assertFails(
    aliceRef.set(validProfilePayload(ALICE_UID, { isSuperAdmin: true }))
  );

  // Spoofed uid mismatch
  await assertFails(
    aliceRef.set(validProfilePayload(BOB_UID))
  );

  // Empty displayName
  await assertFails(
    aliceRef.set(validProfilePayload(ALICE_UID, { displayName: "" }))
  );

  // Create valid, then attempt immutable uid modification & ghost field update
  await assertSucceeds(aliceRef.set(validProfilePayload(ALICE_UID)));
  await assertFails(
    aliceRef.update({
      uid: BOB_UID,
      updatedAt: pastTs(),
    })
  );
  await assertFails(
    aliceRef.update({
      role: "admin",
      updatedAt: pastTs(),
    })
  );
});

test("Hashed contact directory: blocks unauthenticated access and collection listing, allows owner write and signed-in get by hash", async () => {
  const validHash = "a".repeat(64);
  const aliceDb = testEnv.authenticatedContext(ALICE_UID).firestore();
  const bobDb = testEnv.authenticatedContext(BOB_UID).firestore();
  const unauthDb = testEnv.unauthenticatedContext().firestore();

  // Unauthenticated cannot read or list
  await assertFails(unauthDb.collection("rabta_directory").doc(validHash).get());
  await assertFails(unauthDb.collection("rabta_directory").get());

  // Spoofed uid or hash mismatch fails
  await assertFails(
    aliceDb.collection("rabta_directory").doc(validHash).set({
      uid: BOB_UID,
      phoneHash: validHash,
      displayName: "Spoof",
      updatedAt: pastTs(),
    })
  );
  await assertFails(
    aliceDb.collection("rabta_directory").doc("not_a_sha256_hash").set({
      uid: ALICE_UID,
      phoneHash: "not_a_sha256_hash",
      displayName: "Alice",
      updatedAt: pastTs(),
    })
  );

  // Alice writes own hashed phone entry
  await assertSucceeds(
    aliceDb.collection("rabta_directory").doc(validHash).set({
      uid: ALICE_UID,
      phoneHash: validHash,
      displayName: "Alice",
      updatedAt: pastTs(),
    })
  );

  // Signed-in Bob can look up specific hash, but cannot list/scrape collection
  await assertSucceeds(bobDb.collection("rabta_directory").doc(validHash).get());
  await assertFails(bobDb.collection("rabta_directory").get());
  await assertFails(bobDb.collection("rabta_directory").doc(validHash).delete());
});

const CHARLIE_UID = "charlie_outsider_789";

function validChatThreadPayload(chatId, creatorUid, participantUids, overrides = {}) {
  return {
    chatId,
    title: "Alice & Bob",
    type: "DIRECT",
    participantUids,
    participantNames: { [ALICE_UID]: "Alice", [BOB_UID]: "Bob" },
    lastMessage: "Assalam o Alaikum",
    lastMessageTime: "10:00 AM",
    lastMessageEpoch: Date.now(),
    createdBy: creatorUid,
    disappearingSeconds: 0,
    createdAt: pastTs(),
    updatedAt: pastTs(),
    ...overrides,
  };
}

function validChatMessagePayload(chatId, messageId, senderUid, participantUids, overrides = {}) {
  return {
    messageId,
    chatId,
    senderId: senderUid,
    senderName: senderUid === ALICE_UID ? "Alice" : "Bob",
    receiverId: senderUid === ALICE_UID ? BOB_UID : ALICE_UID,
    // New protocol: readable text is never uploaded. content stays empty
    // and the ciphertext envelope carries the payload.
    content: "",
    encryptedPayloadJson: '{"v":1,"alg":"ECIES-P256-HKDF-SHA256-AES256GCM","iv":"aXY=","ciphertext":"Y2lwaGVy","wraps":{}}',
    timestampLabel: "10:01 AM",
    clientTimestampEpoch: Date.now(),
    type: "TEXT",
    deliveryStatus: "SENT",
    participantUids,
    createdAt: pastTs(),
    updatedAt: pastTs(),
    ...overrides,
  };
}

test("Chat threads & messages: blocks unauthenticated access", async () => {
  const unauthDb = testEnv.unauthenticatedContext().firestore();
  const chatId = "direct_alice_bob";
  await assertFails(unauthDb.collection("chats").doc(chatId).get());
  await assertFails(unauthDb.collection("chats").get());
  await assertFails(
    unauthDb.collection("chats").doc(chatId).set(validChatThreadPayload(chatId, ALICE_UID, [ALICE_UID, BOB_UID]))
  );
  await assertFails(unauthDb.collection("chats").doc(chatId).collection("messages").doc("msg_1").get());
});

test("Chat threads: allows participant create/get/list query and blocks non-participants", async () => {
  const aliceDb = testEnv.authenticatedContext(ALICE_UID).firestore();
  const bobDb = testEnv.authenticatedContext(BOB_UID).firestore();
  const charlieDb = testEnv.authenticatedContext(CHARLIE_UID).firestore();
  const chatId = "direct_alice_bob";
  const participants = [ALICE_UID, BOB_UID];

  // Missing thread get returns cleanly for signed-in client check
  await assertSucceeds(aliceDb.collection("chats").doc(chatId).get());

  // Non-participant cannot create a thread they are not in
  await assertFails(
    charlieDb.collection("chats").doc(chatId).set(validChatThreadPayload(chatId, CHARLIE_UID, participants))
  );

  // Alice creates valid chat thread with Bob
  await assertSucceeds(
    aliceDb.collection("chats").doc(chatId).set(validChatThreadPayload(chatId, ALICE_UID, participants))
  );

  // Both Alice and Bob can read and list their own threads
  await assertSucceeds(bobDb.collection("chats").doc(chatId).get());
  await assertSucceeds(aliceDb.collection("chats").where("participantUids", "array-contains", ALICE_UID).get());
  await assertSucceeds(bobDb.collection("chats").where("participantUids", "array-contains", BOB_UID).get());

  // Outsider Charlie cannot read, list unscoped, update, or delete Alice & Bob's chat
  await assertFails(charlieDb.collection("chats").doc(chatId).get());
  await assertFails(charlieDb.collection("chats").get());
  await assertFails(
    charlieDb.collection("chats").doc(chatId).update({ lastMessage: "Hacked", updatedAt: pastTs() })
  );
  await assertFails(charlieDb.collection("chats").doc(chatId).delete());

  // Existing participants cannot mutate immutable participantUids or createdAt
  await assertFails(
    bobDb.collection("chats").doc(chatId).update({ participantUids: [BOB_UID], updatedAt: pastTs() })
  );
});

test("Chat messages: enforces parent chat membership, prevents spoofing, and separates sender vs recipient updates", async () => {
  const aliceDb = testEnv.authenticatedContext(ALICE_UID).firestore();
  const bobDb = testEnv.authenticatedContext(BOB_UID).firestore();
  const charlieDb = testEnv.authenticatedContext(CHARLIE_UID).firestore();
  const chatId = "direct_alice_bob";
  const msgId = "msg_1001";
  const participants = [ALICE_UID, BOB_UID];

  // Orphaned message without parent chat must fail
  await assertFails(
    aliceDb.collection("chats").doc(chatId).collection("messages").doc(msgId)
      .set(validChatMessagePayload(chatId, msgId, ALICE_UID, participants))
  );

  // Create parent chat
  await assertSucceeds(
    aliceDb.collection("chats").doc(chatId).set(validChatThreadPayload(chatId, ALICE_UID, participants))
  );

  // Alice cannot spoof Bob as senderId
  await assertFails(
    aliceDb.collection("chats").doc(chatId).collection("messages").doc(msgId)
      .set(validChatMessagePayload(chatId, msgId, BOB_UID, participants))
  );

  // Outsider Charlie cannot post even if claiming to belong
  await assertFails(
    charlieDb.collection("chats").doc(chatId).collection("messages").doc(msgId)
      .set(validChatMessagePayload(chatId, msgId, CHARLIE_UID, participants))
  );

  // Alice sends valid message
  const msgRefAlice = aliceDb.collection("chats").doc(chatId).collection("messages").doc(msgId);
  const msgRefBob = bobDb.collection("chats").doc(chatId).collection("messages").doc(msgId);
  await assertSucceeds(msgRefAlice.set(validChatMessagePayload(chatId, msgId, ALICE_UID, participants)));

  // Bob reads/lists scoped messages & sends delivery/read receipt + reaction
  await assertSucceeds(
    bobDb.collection("chats").doc(chatId).collection("messages").where("participantUids", "array-contains", BOB_UID).get()
  );
  await assertSucceeds(
    msgRefBob.update({
      deliveryStatus: "READ",
      reaction: "👍",
      updatedAt: pastTs(),
    })
  );

  // Recipient Bob CANNOT alter Alice's message content
  await assertFails(
    msgRefBob.update({
      content: "Tampered text",
      updatedAt: pastTs(),
    })
  );

  // Sender Alice CAN edit her own message content
  await assertSucceeds(
    msgRefAlice.update({
      content: "Assalam o Alaikum Rabta! (edited)",
      editedAtEpoch: Date.now(),
      updatedAt: pastTs(),
    })
  );

  // Sender Alice CAN send an interactive POLL message
  await assertSucceeds(
    aliceDb.collection("chats").doc(chatId).collection("messages").doc("msg_poll_1").set(
      validChatMessagePayload(chatId, "msg_poll_1", ALICE_UID, participants, {
        type: "POLL",
        content: "📊 Poll: Dinner?\n○ Biryani (0)\n○ Karahi (0)",
      })
    )
  );

  // Outsider Charlie cannot read or delete the message
  await assertFails(charlieDb.collection("chats").doc(chatId).collection("messages").doc(msgId).get());
  await assertFails(charlieDb.collection("chats").doc(chatId).collection("messages").doc(msgId).delete());
});

function validStatusPayload(statusId, ownerUid, overrides = {}) {
  const now = Date.now();
  return {
    statusId,
    ownerUid,
    ownerName: "Alice",
    ownerAvatarUrl: "",
    textContent: "Assalam o Alaikum",
    backgroundHex: 0xFF085429,
    createdAtEpoch: now,
    expiresAtEpoch: now + 86400000,
    visibility: "MY_CONTACTS",
    audienceUids: [ALICE_UID, BOB_UID],
    viewerUids: [],
    viewerNames: {},
    createdAt: pastTs(),
    updatedAt: pastTs(),
    ...overrides,
  };
}

test("Statuses: audience can view and record seen, outsiders blocked, owner deletes", async () => {
  const aliceDb = testEnv.authenticatedContext(ALICE_UID).firestore();
  const bobDb = testEnv.authenticatedContext(BOB_UID).firestore();
  const charlieDb = testEnv.authenticatedContext(CHARLIE_UID).firestore();
  const statusId = "status_1001";

  await assertSucceeds(aliceDb.collection("statuses").doc(statusId).set(validStatusPayload(statusId, ALICE_UID)));
  await assertSucceeds(bobDb.collection("statuses").doc(statusId).get());
  await assertSucceeds(
    bobDb.collection("statuses").where("audienceUids", "array-contains", BOB_UID).get()
  );
  // Bob records that he saw it (viewers list for the owner).
  await assertSucceeds(
    bobDb.collection("statuses").doc(statusId).update({
      viewerUids: [BOB_UID],
      viewerNames: { [BOB_UID]: "Bob" },
      updatedAt: pastTs(),
    })
  );
  // Viewer cannot edit the status content; outsider cannot read or view-record.
  await assertFails(
    bobDb.collection("statuses").doc(statusId).update({ textContent: "Tampered", updatedAt: pastTs() })
  );
  await assertFails(charlieDb.collection("statuses").doc(statusId).get());
  await assertFails(
    charlieDb.collection("statuses").doc(statusId).update({
      viewerUids: [CHARLIE_UID],
      viewerNames: { [CHARLIE_UID]: "Charlie" },
      updatedAt: pastTs(),
    })
  );
  await assertFails(bobDb.collection("statuses").doc(statusId).delete());
  await assertSucceeds(aliceDb.collection("statuses").doc(statusId).delete());
});

test("Message receipts: recipient can write deliveredBy/readBy uid lists", async () => {
  const aliceDb = testEnv.authenticatedContext(ALICE_UID).firestore();
  const bobDb = testEnv.authenticatedContext(BOB_UID).firestore();
  const chatId = "direct_alice_bob";
  const msgId = "msg_receipt_1";
  const participants = [ALICE_UID, BOB_UID];
  await assertSucceeds(
    aliceDb.collection("chats").doc(chatId).set(validChatThreadPayload(chatId, ALICE_UID, participants))
  );
  await assertSucceeds(
    aliceDb.collection("chats").doc(chatId).collection("messages").doc(msgId)
      .set(validChatMessagePayload(chatId, msgId, ALICE_UID, participants, {
        deliveredByUids: [],
        readByUids: [],
      }))
  );
  await assertSucceeds(
    bobDb.collection("chats").doc(chatId).collection("messages").doc(msgId).update({
      deliveryStatus: "READ",
      deliveredByUids: [BOB_UID],
      readByUids: [BOB_UID],
      updatedAt: pastTs(),
    })
  );
});

test("Ciphertext messages: envelope with readable content is rejected on create", async () => {
  const aliceDb = testEnv.authenticatedContext(ALICE_UID).firestore();
  const chatId = "direct_alice_bob";
  const participants = [ALICE_UID, BOB_UID];
  await assertSucceeds(
    aliceDb.collection("chats").doc(chatId).set(validChatThreadPayload(chatId, ALICE_UID, participants))
  );
  // Envelope + plaintext content together must fail.
  await assertFails(
    aliceDb.collection("chats").doc(chatId).collection("messages").doc("msg_plain_leak")
      .set(validChatMessagePayload(chatId, "msg_plain_leak", ALICE_UID, participants, {
        content: "readable secret",
      }))
  );
  // Envelope with empty content succeeds.
  await assertSucceeds(
    aliceDb.collection("chats").doc(chatId).collection("messages").doc("msg_cipher_ok")
      .set(validChatMessagePayload(chatId, "msg_cipher_ok", ALICE_UID, participants))
  );
});

test("Public keys: owner publishes, peers read one, nobody lists or writes for others", async () => {
  const aliceDb = testEnv.authenticatedContext(ALICE_UID).firestore();
  const bobDb = testEnv.authenticatedContext(BOB_UID).firestore();
  const payload = {
    uid: ALICE_UID,
    identityPublicKey: "MFkwEwYHKoZIzj0CAQYIKoZIzj0DAQcDQgAE" + "A".repeat(60),
    keyVersion: 1,
    updatedAt: pastTs(),
  };
  await assertSucceeds(aliceDb.collection("public_keys").doc(ALICE_UID).set(payload));
  await assertSucceeds(bobDb.collection("public_keys").doc(ALICE_UID).get());
  await assertFails(bobDb.collection("public_keys").get());
  await assertFails(bobDb.collection("public_keys").doc(ALICE_UID).set({ ...payload, updatedAt: pastTs() }));
  await assertFails(bobDb.collection("public_keys").doc(ALICE_UID).delete());
  // Extra/private fields are rejected by the exact field list.
  await assertFails(
    aliceDb.collection("public_keys").doc(ALICE_UID)
      .set({ ...payload, privateKey: "never", updatedAt: pastTs() })
  );
});

test("Push jobs: participant creates pending job, clients cannot read or forge", async () => {
  const aliceDb = testEnv.authenticatedContext(ALICE_UID).firestore();
  const bobDb = testEnv.authenticatedContext(BOB_UID).firestore();
  const charlieDb = testEnv.authenticatedContext(CHARLIE_UID).firestore();
  const chatId = "direct_alice_bob";
  const participants = [ALICE_UID, BOB_UID];
  await assertSucceeds(
    aliceDb.collection("chats").doc(chatId).set(validChatThreadPayload(chatId, ALICE_UID, participants))
  );
  const job = {
    senderId: ALICE_UID,
    recipientUid: BOB_UID,
    chatId,
    senderName: "Alice",
    chatType: "DIRECT",
    status: "pending",
    createdAt: pastTs(),
    updatedAt: pastTs(),
  };
  const jobId = "a".repeat(64);
  await assertSucceeds(aliceDb.collection("push_jobs").doc(jobId).set(job));
  // Clients (even participants) cannot read/list/update/delete jobs.
  await assertFails(aliceDb.collection("push_jobs").doc(jobId).get());
  await assertFails(bobDb.collection("push_jobs").get());
  await assertFails(aliceDb.collection("push_jobs").doc(jobId).update({ status: "sent" }));
  // Outsider cannot create a job into a chat they are not in.
  await assertFails(
    charlieDb.collection("push_jobs").doc("b".repeat(64))
      .set({ ...job, senderId: CHARLIE_UID, createdAt: pastTs(), updatedAt: pastTs() })
  );
  // Sender cannot forge another sender or a non-pending status.
  await assertFails(
    aliceDb.collection("push_jobs").doc("c".repeat(64))
      .set({ ...job, senderId: BOB_UID, recipientUid: ALICE_UID, createdAt: pastTs(), updatedAt: pastTs() })
  );
  await assertFails(
    aliceDb.collection("push_jobs").doc("d".repeat(64))
      .set({ ...job, status: "sent", createdAt: pastTs(), updatedAt: pastTs() })
  );
});

test("Directory profile photo: visible to signed-in users, NOBODY must publish no photo", async () => {
  const validHash = "b".repeat(64);
  const aliceDb = testEnv.authenticatedContext(ALICE_UID).firestore();
  const bobDb = testEnv.authenticatedContext(BOB_UID).firestore();
  const thumb = "data:image/jpeg;base64," + "A".repeat(2000);
  const entry = (overrides = {}) => ({
    uid: ALICE_UID,
    phoneHash: validHash,
    displayName: "Alice",
    photoUri: thumb,
    statusBio: "Available on Rabta",
    profilePhotoVisibility: "EVERYONE",
    lastSeenVisibility: "EVERYONE",
    updatedAt: pastTs(),
    ...overrides,
  });

  // EVERYONE: photo thumbnail is published and another user can read it.
  await assertSucceeds(aliceDb.collection("rabta_directory").doc(validHash).set(entry()));
  const seenByBob = await bobDb.collection("rabta_directory").doc(validHash).get();
  if (seenByBob.data().photoUri !== thumb) {
    throw new Error("Bob could not see Alice's published profile photo");
  }

  // MY_CONTACTS may still carry the photo (viewing app enforces contacts).
  await assertSucceeds(
    aliceDb.collection("rabta_directory").doc(validHash)
      .set(entry({ profilePhotoVisibility: "MY_CONTACTS" }))
  );

  // NOBODY with a photo still attached is rejected by the rules themselves.
  await assertFails(
    aliceDb.collection("rabta_directory").doc(validHash)
      .set(entry({ profilePhotoVisibility: "NOBODY" }))
  );
  // NOBODY with the photo removed succeeds, and Bob now sees no photo.
  await assertSucceeds(
    aliceDb.collection("rabta_directory").doc(validHash)
      .set(entry({ profilePhotoVisibility: "NOBODY", photoUri: "" }))
  );
  const hiddenFromBob = await bobDb.collection("rabta_directory").doc(validHash).get();
  if (hiddenFromBob.data().photoUri !== "") {
    throw new Error("NOBODY profile photo leaked to another user");
  }

  // Oversized photo payloads are rejected.
  await assertFails(
    aliceDb.collection("rabta_directory").doc(validHash)
      .set(entry({ photoUri: "data:image/jpeg;base64," + "A".repeat(45000) }))
  );
});

test("Group members: creator adds/removes, member leaves, others cannot change membership", async () => {
  const aliceDb = testEnv.authenticatedContext(ALICE_UID).firestore();
  const bobDb = testEnv.authenticatedContext(BOB_UID).firestore();
  const charlieDb = testEnv.authenticatedContext(CHARLIE_UID).firestore();
  const chatId = "group_alice_bob";
  const groupPayload = validChatThreadPayload(chatId, ALICE_UID, [ALICE_UID, BOB_UID], {
    title: "Family Group",
    type: "GROUP",
  });
  await assertSucceeds(aliceDb.collection("chats").doc(chatId).set(groupPayload));

  // A non-creator member cannot add or remove anyone.
  await assertFails(
    bobDb.collection("chats").doc(chatId).update({
      participantUids: [ALICE_UID, BOB_UID, CHARLIE_UID],
      updatedAt: pastTs(),
    })
  );
  await assertFails(
    bobDb.collection("chats").doc(chatId).update({
      participantUids: [BOB_UID],
      updatedAt: pastTs(),
    })
  );
  // An outsider cannot add themselves.
  await assertFails(
    charlieDb.collection("chats").doc(chatId).update({
      participantUids: [ALICE_UID, BOB_UID, CHARLIE_UID],
      updatedAt: pastTs(),
    })
  );

  // Creator adds Charlie; Charlie can now read the group.
  await assertSucceeds(
    aliceDb.collection("chats").doc(chatId).update({
      participantUids: [ALICE_UID, BOB_UID, CHARLIE_UID],
      participantNames: { [ALICE_UID]: "Alice", [BOB_UID]: "Bob", [CHARLIE_UID]: "Charlie" },
      updatedAt: pastTs(),
    })
  );
  await assertSucceeds(charlieDb.collection("chats").doc(chatId).get());

  // Bob leaves by removing only himself; afterwards he cannot read it.
  await assertSucceeds(
    bobDb.collection("chats").doc(chatId).update({
      participantUids: [ALICE_UID, CHARLIE_UID],
      participantNames: { [ALICE_UID]: "Alice", [CHARLIE_UID]: "Charlie" },
      updatedAt: pastTs(),
    })
  );
  await assertFails(bobDb.collection("chats").doc(chatId).get());

  // Creator removes Charlie.
  await assertSucceeds(
    aliceDb.collection("chats").doc(chatId).update({
      participantUids: [ALICE_UID],
      participantNames: { [ALICE_UID]: "Alice" },
      updatedAt: pastTs(),
    })
  );
  await assertFails(charlieDb.collection("chats").doc(chatId).get());

  // A direct chat can never change participants or turn into a group.
  const directId = "direct_alice_bob_2";
  await assertSucceeds(
    aliceDb.collection("chats").doc(directId)
      .set(validChatThreadPayload(directId, ALICE_UID, [ALICE_UID, BOB_UID]))
  );
  await assertFails(
    aliceDb.collection("chats").doc(directId).update({
      participantUids: [ALICE_UID, BOB_UID, CHARLIE_UID],
      updatedAt: pastTs(),
    })
  );
  await assertFails(
    aliceDb.collection("chats").doc(directId).update({
      type: "GROUP",
      updatedAt: pastTs(),
    })
  );
});

test("Server-side admin: admins/{uid} only, no self-grant, admin reads users but never chats", async () => {
  const aliceDb = testEnv.authenticatedContext(ALICE_UID).firestore();
  const bobDb = testEnv.authenticatedContext(BOB_UID).firestore();
  const charlieDb = testEnv.authenticatedContext(CHARLIE_UID).firestore();
  const adminDoc = (uid, overrides = {}) => ({
    uid,
    role: "ADMIN",
    active: true,
    createdAt: pastTs(),
    updatedAt: pastTs(),
    ...overrides,
  });

  // Seed: Alice is the first admin (console-created in production) and Bob
  // has a normal profile. Seeding bypasses rules like the Firebase console.
  await testEnv.withSecurityRulesDisabled(async (context) => {
    const db = context.firestore();
    await db.collection("admins").doc(ALICE_UID)
      .set(adminDoc(ALICE_UID, { role: "SUPER_ADMIN" }));
    await db.collection("users").doc(BOB_UID).set(validProfilePayload(BOB_UID));
    const chatId = "direct_bob_charlie";
    await db.collection("chats").doc(chatId).set(
      validChatThreadPayload(chatId, BOB_UID, [BOB_UID, CHARLIE_UID], {
        participantNames: { [BOB_UID]: "Bob", [CHARLIE_UID]: "Charlie" },
      })
    );
  });

  // Nobody can grant themselves admin, list admins, or read another admin doc.
  await assertFails(bobDb.collection("admins").doc(BOB_UID).set(adminDoc(BOB_UID)));
  await assertFails(bobDb.collection("admins").get());
  await assertFails(bobDb.collection("admins").doc(ALICE_UID).get());
  // Checking own admin doc is allowed (it simply does not exist for Bob).
  await assertSucceeds(bobDb.collection("admins").doc(BOB_UID).get());
  await assertSucceeds(aliceDb.collection("admins").doc(ALICE_UID).get());

  // Non-admin cannot list users; admin can.
  await assertFails(bobDb.collection("users").get());
  await assertSucceeds(aliceDb.collection("users").get());
  await assertSucceeds(aliceDb.collection("users").doc(BOB_UID).get());

  // Admin may change only accountStatus on another user, nothing else.
  await assertSucceeds(
    aliceDb.collection("users").doc(BOB_UID)
      .update({ accountStatus: "SUSPENDED", updatedAt: pastTs() })
  );
  await assertFails(
    aliceDb.collection("users").doc(BOB_UID)
      .update({ displayName: "Hijacked", updatedAt: pastTs() })
  );
  // The user themselves cannot set their own accountStatus.
  await assertFails(
    bobDb.collection("users").doc(BOB_UID)
      .update({ accountStatus: "APPROVED", updatedAt: pastTs() })
  );

  // Admin has NO access to other people's chats.
  await assertFails(aliceDb.collection("chats").doc("direct_bob_charlie").get());

  // Audit log: admin appends own entries; nobody edits or deletes history.
  const logRef = aliceDb.collection("admin_audit_logs").doc("log_1");
  await assertSucceeds(logRef.set({
    adminUid: ALICE_UID,
    action: "SUSPEND_USER",
    targetId: BOB_UID,
    details: "Account status set to SUSPENDED",
    createdAt: pastTs(),
  }));
  await assertFails(logRef.update({ details: "rewritten" }));
  await assertFails(logRef.delete());
  await assertFails(bobDb.collection("admin_audit_logs").doc("log_2").set({
    adminUid: BOB_UID,
    action: "SUSPEND_USER",
    targetId: ALICE_UID,
    details: "fake",
    createdAt: pastTs(),
  }));

  // An existing admin can appoint another admin; then Bob can list users.
  await assertSucceeds(aliceDb.collection("admins").doc(BOB_UID).set(adminDoc(BOB_UID)));
  await assertSucceeds(bobDb.collection("users").get());
  // Deactivating removes admin rights again.
  await assertSucceeds(
    aliceDb.collection("admins").doc(BOB_UID)
      .update({ active: false, updatedAt: pastTs() })
  );
  await assertFails(bobDb.collection("users").get());
  void charlieDb;
});
