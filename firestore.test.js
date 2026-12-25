import { createRequire } from "node:module";
import { test, before, after, beforeEach } from "node:test";
import fs from "node:fs";

const require = createRequire(import.meta.url);
const rulesPkg = process.env.NODE_PATH
  ? `${process.env.NODE_PATH}/@firebase/rules-unit-testing`
  : "@firebase/rules-unit-testing";
const {
  initializeTestEnvironment,
  assertFails,
  assertSucceeds,
} = require(rulesPkg);

let testEnv;
const PROJECT_ID = process.env.GCP_PROJECT || "demo-no-project";
const CITIZEN_UID = "citizen_alice_101";
const OTHER_UID = "citizen_bob_202";
const OFFICIAL_UID = "official_ravi_303";
const ADMIN_EMAIL = "upparvinny@gmail.com";

const [emulatorHost, emulatorPortStr] = (
  process.env.FIRESTORE_EMULATOR_HOST || "127.0.0.1:8085"
).split(":");
const emulatorPort = parseInt(emulatorPortStr, 10);

function nowPast(offsetMs = 1000) {
  return new Date(Date.now() - offsetMs);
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

function sampleLandRecordPayload(id = "parcel-101") {
  const ts = nowPast(2000);
  return {
    id,
    surveyNumber: "SAMPLE-SY-101/1A",
    propertyId: "KAR-BLR-YEL-101",
    ownerName: "Illustrative Sample Owner A",
    areaSqMeters: 2450,
    areaDisplay: "2450 sq.m (0 Ac 24 Gu)",
    village: "Yelahanka",
    taluk: "Bengaluru North",
    district: "Bengaluru Urban",
    state: "Karnataka",
    landUse: "RESIDENTIAL",
    verificationStatus: "VERIFIED",
    disputeStatus: "NONE",
    restrictionNote: null,
    centroid: { lat: 13.1008, lng: 77.5962 },
    boundaryPoints: [
      { lat: 13.101, lng: 77.596 },
      { lat: 13.101, lng: 77.5964 },
      { lat: 13.1006, lng: 77.5964 },
      { lat: 13.1006, lng: 77.596 },
      { lat: 13.101, lng: 77.596 },
    ],
    boundarySummary: "4-vertex polygon centered at 13.1008, 77.5962",
    lastUpdatedAt: "2026-01-15T10:00:00Z",
    dataSource: "LandGov Sample Registry",
    isIllustrativeSample: true,
    updatedAt: ts,
  };
}

test("Unauthenticated user: denied private collections & mutations, allowed public parcel read", async () => {
  await testEnv.withSecurityRulesDisabled(async (ctx) => {
    await ctx
      .firestore()
      .collection("landRecords")
      .doc("parcel-101")
      .set(sampleLandRecordPayload("parcel-101"));
  });

  const unauthDb = testEnv.unauthenticatedContext().firestore();
  await assertSucceeds(unauthDb.collection("landRecords").get());
  await assertFails(unauthDb.collection("users").doc(CITIZEN_UID).get());
  await assertFails(unauthDb.collection("documents").get());
  await assertFails(unauthDb.collection("applications").get());
  await assertFails(unauthDb.collection("complaints").get());
  await assertFails(unauthDb.collection("auditLogs").get());
  await assertFails(
    unauthDb.collection("landRecords").doc("parcel-102").set(sampleLandRecordPayload("parcel-102"))
  );
});

test("Citizen account creation & profile/private-info isolation", async () => {
  const citizenCtx = testEnv.authenticatedContext(CITIZEN_UID, {
    email: "alice@example.com",
    email_verified: true,
  });
  const citizenDb = citizenCtx.firestore();
  const ts = nowPast(2000);

  await assertSucceeds(
    citizenDb.collection("users").doc(CITIZEN_UID).set({
      uid: CITIZEN_UID,
      fullName: "Alice Kumar",
      role: "CITIZEN",
      pendingOfficialRequest: false,
      createdAt: ts,
      updatedAt: ts,
    })
  );

  const sampleSha256 = "a".repeat(64);
  await assertSucceeds(
    citizenDb
      .collection("users")
      .doc(CITIZEN_UID)
      .collection("private")
      .doc("info")
      .set({
        uid: CITIZEN_UID,
        email: "alice@example.com",
        phone: "+91 9845000001",
        emailVerified: true,
        securityQuestion: "What was the name of your first school?",
        securityAnswerHash: sampleSha256,
        updatedAt: ts,
      })
  );

  // Partial update on private info allowed with valid fields, rejected with non-SHA-256 hash
  await assertSucceeds(
    citizenDb
      .collection("users")
      .doc(CITIZEN_UID)
      .collection("private")
      .doc("info")
      .update({
        phone: "+91 9845000009",
        updatedAt: nowPast(500),
      })
  );
  await assertFails(
    citizenDb
      .collection("users")
      .doc(CITIZEN_UID)
      .collection("private")
      .doc("info")
      .update({
        securityAnswerHash: "plaintext-not-sha256",
        updatedAt: nowPast(400),
      })
  );

  // Self-escalation to OFFICIAL is rejected
  await assertFails(
    citizenDb.collection("users").doc(OTHER_UID).set({
      uid: OTHER_UID,
      fullName: "Malicious Escalator",
      role: "OFFICIAL",
      pendingOfficialRequest: false,
      createdAt: ts,
      updatedAt: ts,
    })
  );

  // Citizen can request Official promotion without mutating role or createdAt
  await assertSucceeds(
    citizenDb.collection("users").doc(CITIZEN_UID).update({
      pendingOfficialRequest: true,
      updatedAt: nowPast(500),
    })
  );

  // Citizen cannot escalate own role directly
  await assertFails(
    citizenDb.collection("users").doc(CITIZEN_UID).update({
      role: "OFFICIAL",
      updatedAt: nowPast(200),
    })
  );

  // Future timestamp tampered write is denied
  await assertFails(
    citizenDb.collection("users").doc(CITIZEN_UID).update({
      fullName: "Future Tamper",
      updatedAt: new Date(Date.now() + 60000),
    })
  );

  // Cross-user private profile read denied
  const bobDb = testEnv
    .authenticatedContext(OTHER_UID, { email: "bob@example.com", email_verified: true })
    .firestore();
  await assertFails(bobDb.collection("users").doc(CITIZEN_UID).get());
  await assertFails(
    bobDb.collection("users").doc(CITIZEN_UID).collection("private").doc("info").get()
  );
});

test("Email spoofing defense: unverified admin email cannot exercise Official privileges", async () => {
  const spoofedDb = testEnv
    .authenticatedContext("spoof_uid", {
      email: ADMIN_EMAIL,
      email_verified: false,
    })
    .firestore();

  await assertFails(
    spoofedDb.collection("landRecords").doc("parcel-101").set(sampleLandRecordPayload("parcel-101"))
  );
  await assertFails(spoofedDb.collection("auditLogs").get());
});

test("Bootstrapped Official: can seed parcels, update status, approve official role, and view audit logs", async () => {
  const adminDb = testEnv
    .authenticatedContext(OFFICIAL_UID, {
      email: ADMIN_EMAIL,
      email_verified: true,
    })
    .firestore();

  await assertSucceeds(
    adminDb.collection("landRecords").doc("parcel-101").set(sampleLandRecordPayload("parcel-101"))
  );

  await assertSucceeds(
    adminDb
      .collection("landRecords")
      .doc("parcel-101")
      .update({
        verificationStatus: "PENDING",
        disputeStatus: "UNDER_REVIEW",
        restrictionNote: "Survey field verification scheduled",
        lastUpdatedAt: "2026-12-21T10:00:00Z",
        updatedAt: nowPast(500),
      })
  );

  await assertSucceeds(
    adminDb
      .collection("meta")
      .doc("seed")
      .set({
        seeded: true,
        seededBy: OFFICIAL_UID,
        seededAt: nowPast(500),
        parcelCount: 45,
        datasetVersion: 3,
      })
  );

  await assertSucceeds(
    adminDb.collection("auditLogs").doc("log_1").set({
      id: "log_1",
      actorUserId: OFFICIAL_UID,
      actorName: "Admin Officer",
      actorRole: "OFFICIAL",
      action: "SEED_SAMPLE_DATA",
      entityType: "SYSTEM",
      entityId: "REGISTRY",
      summary: "Seeded 45 Karnataka illustrative parcels",
      timestamp: nowPast(400),
    })
  );
});

test("Citizen documents, applications, complaints: filtered queries succeed; unfiltered fail", async () => {
  const citizenDb = testEnv
    .authenticatedContext(CITIZEN_UID, {
      email: "alice@example.com",
      email_verified: true,
    })
    .firestore();
  const ts = nowPast(1000);

  await assertSucceeds(
    citizenDb.collection("documents").doc("doc_1").set({
      id: "doc_1",
      propertyId: "KAR-BLR-YEL-101",
      surveyNumber: "SAMPLE-SY-101/1A",
      title: "Sale Deed Copy",
      documentType: "DEED",
      mimeType: "application/pdf",
      fileSizeBytes: 245760,
      originalFileName: "sale_deed.pdf",
      uploadedByUserId: CITIZEN_UID,
      uploadedByName: "Alice Kumar",
      verificationStatus: "PENDING",
      reviewNotes: null,
      uploadedAt: "2026-12-21T09:00:00Z",
      reviewedAt: null,
      updatedAt: ts,
      history: [{ timestamp: "2026-12-21T09:00:00Z", actor: "Alice Kumar", action: "Uploaded" }],
    })
  );

  await assertSucceeds(
    citizenDb.collection("applications").doc("app_1").set({
      id: "app_1",
      applicantUserId: CITIZEN_UID,
      applicantName: "Alice Kumar",
      propertyId: "KAR-BLR-YEL-101",
      surveyNumber: "SAMPLE-SY-101/1A",
      applicationType: "BOUNDARY_SURVEY",
      description: "Requesting podi boundary re-survey of North-East corner.",
      status: "SUBMITTED",
      officialRemarks: null,
      submittedAt: "2026-12-21T09:05:00Z",
      updatedAt: ts,
      timeline: [{ timestamp: "2026-12-21T09:05:00Z", status: "SUBMITTED", note: "Submitted by citizen" }],
    })
  );

  await assertSucceeds(
    citizenDb.collection("complaints").doc("cmp_1").set({
      id: "cmp_1",
      complainantUserId: CITIZEN_UID,
      complainantName: "Alice Kumar",
      propertyId: "KAR-BLR-YEL-101",
      surveyNumber: "SAMPLE-SY-101/1A",
      category: "BOUNDARY_DISPUTE",
      subject: "Fence encroachment on East boundary",
      description: "Neighboring plot compound wall extends 1.2m into survey boundary.",
      status: "SUBMITTED",
      resolutionNotes: null,
      submittedAt: "2026-12-21T09:10:00Z",
      updatedAt: ts,
    })
  );

  // Scoped citizen queries succeed
  await assertSucceeds(
    citizenDb.collection("documents").where("uploadedByUserId", "==", CITIZEN_UID).get()
  );
  await assertSucceeds(
    citizenDb.collection("applications").where("applicantUserId", "==", CITIZEN_UID).get()
  );
  await assertSucceeds(
    citizenDb.collection("complaints").where("complainantUserId", "==", CITIZEN_UID).get()
  );

  // Unfiltered citizen list queries must fail
  await assertFails(citizenDb.collection("documents").get());
  await assertFails(citizenDb.collection("applications").get());
  await assertFails(citizenDb.collection("complaints").get());

  // Uploaded file chunks under /documents/doc_1/files/chunk_0
  const otherDb = testEnv
    .authenticatedContext(OTHER_UID, { email: "bob@example.com", email_verified: true })
    .firestore();
  const adminDb = testEnv
    .authenticatedContext(OFFICIAL_UID, { email: ADMIN_EMAIL, email_verified: true })
    .firestore();
  const chunkRef = citizenDb
    .collection("documents")
    .doc("doc_1")
    .collection("files")
    .doc("chunk_0");

  await assertSucceeds(
    chunkRef.set({
      uploadedByUserId: CITIZEN_UID,
      chunkIndex: 0,
      totalChunks: 1,
      mimeType: "application/pdf",
      originalFileName: "sale_deed.pdf",
      base64Data: "JVBERi0xLjQK",
      createdAt: ts,
    })
  );

  // Owner & Official can read uploaded chunk
  await assertSucceeds(chunkRef.get());
  await assertSucceeds(
    adminDb.collection("documents").doc("doc_1").collection("files").get()
  );

  // Another citizen cannot read or modify/delete the chunk
  await assertFails(
    otherDb.collection("documents").doc("doc_1").collection("files").doc("chunk_0").get()
  );
  await assertFails(chunkRef.update({ base64Data: "TAMPERED" }));
  await assertFails(chunkRef.delete());

  // Oversized chunk (>650000 chars) must fail
  await assertFails(
    citizenDb
      .collection("documents")
      .doc("doc_1")
      .collection("files")
      .doc("chunk_big")
      .set({
        uploadedByUserId: CITIZEN_UID,
        chunkIndex: 0,
        totalChunks: 1,
        mimeType: "application/pdf",
        originalFileName: "huge.pdf",
        base64Data: "A".repeat(650001),
        createdAt: ts,
      })
  );
});

test("Unified ledger: citizen registration, transfer acceptance, official block commit, and immutability", async () => {
  const citizenDb = testEnv
    .authenticatedContext(CITIZEN_UID, { email: "alice@example.com", email_verified: true })
    .firestore();
  const buyerDb = testEnv
    .authenticatedContext(OTHER_UID, { email: "bob@example.com", email_verified: true })
    .firestore();
  const adminDb = testEnv
    .authenticatedContext(OFFICIAL_UID, { email: ADMIN_EMAIL, email_verified: true })
    .firestore();

  const ts = nowPast(1000);
  const hashA = "a".repeat(64);
  const hashB = "b".repeat(64);
  const hashGenesis = "0".repeat(64);

  // Citizen registers property in PENDING_VERIFICATION
  await assertSucceeds(
    citizenDb.collection("ledgerProperties").doc("KA-BLR-2026-901").set({
      propertyId: "KA-BLR-2026-901",
      surveyNumber: "101/2A",
      subdivisionNumber: "1",
      district: "Bengaluru Urban",
      taluk: "Yelahanka",
      hobli: "Yelahanka",
      village: "Jakkur",
      area: "2400 sq.ft",
      currentOwnerReference: "CITIZEN-ALICE",
      submittedByUserId: CITIZEN_UID,
      registrationStatus: "PENDING_VERIFICATION",
      documentHash: hashA,
      fileName: "deed.pdf",
      pendingTransferLock: false,
      createdAt: ts,
      updatedAt: ts,
    })
  );

  // Citizen cannot self-approve registration or write ledgerTransactions
  await assertFails(
    citizenDb.collection("ledgerProperties").doc("KA-BLR-2026-901").update({
      registrationStatus: "ACTIVE",
      updatedAt: nowPast(500),
    })
  );
  await assertFails(
    citizenDb.collection("ledgerTransactions").doc("TX_FORGED").set({
      txId: "TX_FORGED",
      blockNumber: 1,
      blockReference: "BLOCK-0001",
      previousBlockHash: hashGenesis,
      blockHash: hashB,
      propertyId: "KA-BLR-2026-901",
      txType: "GENESIS_REGISTER",
      previousOwnerReference: "GENESIS",
      newOwnerReference: "CITIZEN-ALICE",
      officerReference: "FAKE",
      documentHash: hashA,
      status: "CONFIRMED",
      remarks: "Attempt",
      mspId: "OfficerMSP",
      recordedByUserId: CITIZEN_UID,
      timestamp: nowPast(500),
    })
  );

  // Official approves property and appends genesis block
  await assertSucceeds(
    adminDb.collection("ledgerProperties").doc("KA-BLR-2026-901").update({
      registrationStatus: "ACTIVE",
      verifiedBy: "OFFICIAL",
      lastTxId: "TX_0001",
      blockReference: "BLOCK-0001",
      updatedAt: nowPast(400),
    })
  );
  await assertSucceeds(
    adminDb.collection("ledgerTransactions").doc("TX_0001").set({
      txId: "TX_0001",
      blockNumber: 1,
      blockReference: "BLOCK-0001",
      previousBlockHash: hashGenesis,
      blockHash: hashB,
      propertyId: "KA-BLR-2026-901",
      txType: "GENESIS_REGISTER",
      previousOwnerReference: "GENESIS",
      newOwnerReference: "CITIZEN-ALICE",
      officerReference: "OFFICIAL",
      documentHash: hashA,
      status: "CONFIRMED",
      remarks: "Approved on Firestore ledger",
      mspId: "OfficerMSP",
      recordedByUserId: OFFICIAL_UID,
      timestamp: nowPast(400),
    })
  );

  // Ledger transactions are strictly immutable even for Official
  await assertFails(
    adminDb.collection("ledgerTransactions").doc("TX_0001").update({ remarks: "Tampered" })
  );

  // Citizen initiates transfer -> Buyer accepts -> Official commits
  await assertSucceeds(
    citizenDb.collection("transferRequests").doc("TR_001").set({
      requestId: "TR_001",
      propertyId: "KA-BLR-2026-901",
      sellerOwnerRef: "CITIZEN-ALICE",
      buyerOwnerRef: "CITIZEN-BOB",
      initiatedByUserId: CITIZEN_UID,
      buyerAccepted: false,
      documentHash: hashA,
      status: "INITIATED",
      createdAt: nowPast(300),
      updatedAt: nowPast(300),
    })
  );
  await assertSucceeds(
    buyerDb.collection("transferRequests").doc("TR_001").update({
      buyerAccepted: true,
      buyerAcceptedByUserId: OTHER_UID,
      status: "BUYER_ACCEPTED",
      updatedAt: nowPast(200),
    })
  );
  await assertSucceeds(
    adminDb.collection("transferRequests").doc("TR_001").update({
      status: "APPROVED",
      fabricTxId: "TX_0002",
      updatedAt: nowPast(100),
    })
  );
});

test("Hash verifications and ownership verification logs: user isolation and append-only", async () => {
  const citizenDb = testEnv
    .authenticatedContext(CITIZEN_UID, { email: "alice@example.com", email_verified: true })
    .firestore();
  const otherDb = testEnv
    .authenticatedContext(OTHER_UID, { email: "bob@example.com", email_verified: true })
    .firestore();
  const adminDb = testEnv
    .authenticatedContext(OFFICIAL_UID, { email: ADMIN_EMAIL, email_verified: true })
    .firestore();
  const ts = nowPast(1000);
  const hashA = "a".repeat(64);

  await assertSucceeds(
    citizenDb.collection("hashVerifications").doc("HV_1").set({
      id: "HV_1",
      userId: CITIZEN_UID,
      expectedHash: hashA,
      computedHash: hashA,
      integrityValid: true,
      status: "MATCH",
      sourceLabel: "deed.pdf",
      fileSizeBytes: 1200,
      createdAt: ts,
    })
  );
  await assertSucceeds(
    citizenDb.collection("verificationLogs").doc("VL_1").set({
      id: "VL_1",
      userId: CITIZEN_UID,
      userName: "Alice Kumar",
      queryText: "KAR-BLR-YEL-101",
      propertyId: "KAR-BLR-YEL-101",
      surveyNumber: "SY-101/A",
      status: "VERIFIED",
      sourceAuthority: "LandGov Firestore Sandbox",
      authorized: true,
      checkedAt: ts,
    })
  );

  // Owner & Official can read; other citizen cannot read or query unfiltered
  await assertSucceeds(citizenDb.collection("hashVerifications").where("userId", "==", CITIZEN_UID).get());
  await assertSucceeds(adminDb.collection("verificationLogs").get());
  await assertFails(otherDb.collection("hashVerifications").doc("HV_1").get());
  await assertFails(otherDb.collection("verificationLogs").get());
  await assertFails(citizenDb.collection("hashVerifications").doc("HV_1").update({ integrityValid: false }));
});

