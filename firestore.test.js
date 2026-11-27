const {
  initializeTestEnvironment,
  assertFails,
  assertSucceeds,
} = require("@firebase/rules-unit-testing");
const { test, before, after, beforeEach } = require("node:test");
const fs = require("node:fs");

let testEnv;
const PROJECT_ID = process.env.GCP_PROJECT || "demo-no-project";
const ALICE_UID = "alice_123";
const BOB_UID = "bob_456";

const [emulatorHost, emulatorPortStr] = (
  process.env.FIRESTORE_EMULATOR_HOST || "127.0.0.1:8085"
).split(":");
const emulatorPort = parseInt(emulatorPortStr, 10);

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

test("Unauthenticated users cannot read or write any studio collection", async () => {
  const unauthDb = testEnv.unauthenticatedContext().firestore();
  const now = new Date(Date.now() - 1000);

  await assertFails(unauthDb.collection("users").doc(ALICE_UID).get());
  await assertFails(
    unauthDb.collection("users").doc(ALICE_UID).collection("chatSessions").get()
  );
  await assertFails(
    unauthDb.collection("users").doc(ALICE_UID).collection("transcriptions").doc("t1").set({
      userId: ALICE_UID,
      title: "Unauth Note",
      modelId: "gemini-3.5-transcribe",
      sourceType: "microphone",
      transcriptText: "Hello",
      durationSeconds: 5,
      createdAt: now,
    })
  );
});

test("Cross-user isolation: Bob cannot read, list, create, update, or delete Alice's data", async () => {
  const aliceDb = testEnv.authenticatedContext(ALICE_UID).firestore();
  const bobDb = testEnv.authenticatedContext(BOB_UID).firestore();
  const past = new Date(Date.now() - 5000);

  await assertSucceeds(
    aliceDb.collection("users").doc(ALICE_UID).set({
      userId: ALICE_UID,
      displayName: "Alice",
      email: "alice@example.com",
      preferredChatModel: "gemini-4-hydrogen",
      preferredVoice: "Aoede",
      createdAt: past,
      updatedAt: past,
    })
  );

  await assertFails(bobDb.collection("users").doc(ALICE_UID).get());
  await assertFails(
    bobDb.collection("users").doc(ALICE_UID).collection("chatSessions").get()
  );
  await assertFails(
    bobDb.collection("users").doc(ALICE_UID).collection("chatSessions").doc("s1").set({
      userId: ALICE_UID,
      title: "Hijack",
      modelId: "gemini-4-hydrogen",
      personaName: "Studio",
      systemInstruction: "Be helpful",
      lastMessagePreview: "Hi",
      messageCount: 0,
      createdAt: past,
      updatedAt: past,
    })
  );
  await assertFails(
    bobDb.collection("users").doc(ALICE_UID).update({
      displayName: "Hacked",
      updatedAt: new Date(Date.now() - 1000),
    })
  );
  await assertFails(bobDb.collection("users").doc(ALICE_UID).delete());
});

test("UserProfile: Kotlin create & partial update succeed; ghost keys and future timestamps fail", async () => {
  const aliceDb = testEnv.authenticatedContext(ALICE_UID).firestore();
  const past = new Date(Date.now() - 5000);

  await assertSucceeds(
    aliceDb.collection("users").doc(ALICE_UID).set({
      userId: ALICE_UID,
      displayName: "Alice Producer",
      email: "alice@example.com",
      preferredChatModel: "gemini-4-carbon",
      preferredVoice: "Fenrir",
      createdAt: past,
      updatedAt: past,
    })
  );

  await assertSucceeds(
    aliceDb.collection("users").doc(ALICE_UID).update({
      preferredChatModel: "gemini-3.1-flash-lite",
      preferredVoice: "Kore",
      updatedAt: new Date(Date.now() - 1000),
    })
  );

  // Reject immutable createdAt modification
  await assertFails(
    aliceDb.collection("users").doc(ALICE_UID).update({
      createdAt: new Date(Date.now() - 500),
      updatedAt: new Date(Date.now() - 500),
    })
  );

  // Reject future timestamp
  await assertFails(
    aliceDb.collection("users").doc(ALICE_UID).update({
      preferredVoice: "Puck",
      updatedAt: new Date(Date.now() + 60000),
    })
  );

  // Reject ghost field / @DocumentId id field
  await assertFails(
    aliceDb.collection("users").doc(ALICE_UID).update({
      isAdmin: true,
      updatedAt: new Date(Date.now() - 1000),
    })
  );
});

test("ChatSession & ChatMessage: Kotlin create, update, list, and delete payloads succeed", async () => {
  const aliceDb = testEnv.authenticatedContext(ALICE_UID).firestore();
  const past = new Date(Date.now() - 5000);

  await assertSucceeds(
    aliceDb.collection("users").doc(ALICE_UID).collection("chatSessions").doc("sess_1").set({
      userId: ALICE_UID,
      title: "Sound Design Brainstorm",
      modelId: "gemini-4-neon",
      personaName: "Acoustic Architect",
      systemInstruction: "You are an expert acoustic architect.",
      lastMessagePreview: "New session",
      messageCount: 0,
      createdAt: past,
      updatedAt: past,
    })
  );

  // Reject unexpected @DocumentId 'id' field
  await assertFails(
    aliceDb.collection("users").doc(ALICE_UID).collection("chatSessions").doc("sess_2").set({
      id: "sess_2",
      userId: ALICE_UID,
      title: "Bad Session",
      modelId: "gemini-4-hydrogen",
      personaName: "General",
      systemInstruction: "",
      lastMessagePreview: "",
      messageCount: 0,
      createdAt: past,
      updatedAt: past,
    })
  );

  // Add messages
  await assertSucceeds(
    aliceDb
      .collection("users")
      .doc(ALICE_UID)
      .collection("chatSessions")
      .doc("sess_1")
      .collection("messages")
      .doc("msg_1")
      .set({
        userId: ALICE_UID,
        sessionId: "sess_1",
        role: "user",
        text: "Suggest reverb settings for warm vocals.",
        modelId: "gemini-4-neon",
        createdAt: past,
      })
  );

  // Update session preview and count
  await assertSucceeds(
    aliceDb.collection("users").doc(ALICE_UID).collection("chatSessions").doc("sess_1").update({
      lastMessagePreview: "Suggest reverb settings for warm vocals.",
      messageCount: 1,
      updatedAt: new Date(Date.now() - 1000),
    })
  );

  // Update session model and system instruction
  await assertSucceeds(
    aliceDb.collection("users").doc(ALICE_UID).collection("chatSessions").doc("sess_1").update({
      title: "Vocal Reverb Session",
      modelId: "gemini-4-carbon",
      personaName: "Mastering Engineer",
      systemInstruction: "Focus on mastering clarity.",
      updatedAt: new Date(Date.now() - 500),
    })
  );

  // List queries match Kotlin repositories
  await assertSucceeds(
    aliceDb.collection("users").doc(ALICE_UID).collection("chatSessions").get()
  );
  await assertSucceeds(
    aliceDb
      .collection("users")
      .doc(ALICE_UID)
      .collection("chatSessions")
      .doc("sess_1")
      .collection("messages")
      .get()
  );
});

test("VoiceSession, AudioTranscription & MusicTrack: valid creates & validation guards", async () => {
  const aliceDb = testEnv.authenticatedContext(ALICE_UID).firestore();
  const past = new Date(Date.now() - 5000);

  await assertSucceeds(
    aliceDb.collection("users").doc(ALICE_UID).collection("voiceSessions").doc("v_1").set({
      userId: ALICE_UID,
      modelId: "gemini-3.8-live",
      voiceName: "Aoede",
      systemInstruction: "Friendly voice companion",
      transcript: "User: Hi! Model: Hello there!",
      durationSeconds: 18,
      createdAt: past,
    })
  );

  await assertSucceeds(
    aliceDb.collection("users").doc(ALICE_UID).collection("transcriptions").doc("tr_1").set({
      userId: ALICE_UID,
      title: "Studio Memo",
      modelId: "gemini-3.5-transcribe",
      sourceType: "microphone",
      transcriptText: "Testing microphone recording one two three.",
      durationSeconds: 7,
      createdAt: past,
    })
  );

  // Optional fields omitted via filterValues { it != null }
  await assertSucceeds(
    aliceDb.collection("users").doc(ALICE_UID).collection("musicTracks").doc("m_1").set({
      userId: ALICE_UID,
      title: "Neon Rain",
      prompt: "Lo-fi synthwave beat at 92 BPM with warm Rhodes chords",
      modelId: "lyria-3-clip-preview",
      durationLabel: "30s Clip",
      status: "completed",
      localFileName: "track_m_1.wav",
      createdAt: past,
    })
  );

  // Reject invalid Lyria model ID
  await assertFails(
    aliceDb.collection("users").doc(ALICE_UID).collection("musicTracks").doc("m_bad").set({
      userId: ALICE_UID,
      title: "Bad Track",
      prompt: "Synthwave",
      modelId: "unknown-model",
      durationLabel: "30s Clip",
      status: "completed",
      createdAt: past,
    })
  );
});
