const {
  initializeTestEnvironment,
  assertFails,
  assertSucceeds,
} = require("@firebase/rules-unit-testing");
const { test, before, after, beforeEach } = require("node:test");
const fs = require("node:fs");

let testEnv;
const PROJECT_ID = process.env.GCP_PROJECT || "demo-no-project";
const ADMIN_UID = "admin_123";
const OPERATOR_UID = "operator_456";
const VIEWER_UID = "viewer_789";
const AUDITOR_UID = "auditor_101";
const MEMBER_UID = "member_202";
const OUTSIDER_UID = "outsider_999";

const [emulatorHost, emulatorPortStr] = (
  process.env.FIRESTORE_EMULATOR_HOST || "127.0.0.1:8085"
).split(":");
const emulatorPort = parseInt(emulatorPortStr, 10);

function pastDate(msOffset = 5000) {
  return new Date(Date.now() - msOffset);
}

function futureDate(msOffset = 86400000) {
  return new Date(Date.now() + msOffset);
}

async function seedOrgWithRoles() {
  const created = pastDate(20000);
  await testEnv.withSecurityRulesDisabled(async (ctx) => {
    const db = ctx.firestore();
    await db.collection("orgs").doc("org_nebula").set({
      ownerId: ADMIN_UID,
      name: "Nebula Studio",
      planId: "TEAM",
      memberUids: [ADMIN_UID, OPERATOR_UID, VIEWER_UID, AUDITOR_UID, MEMBER_UID],
      roles: {
        [ADMIN_UID]: "ORG_ADMIN",
        [OPERATOR_UID]: "OPERATOR",
        [VIEWER_UID]: "VIEWER",
        [AUDITOR_UID]: "AUDITOR",
        [MEMBER_UID]: "MEMBER",
      },
      memberNames: {
        [ADMIN_UID]: "Admin User",
        [OPERATOR_UID]: "Operator User",
        [VIEWER_UID]: "Viewer User",
        [AUDITOR_UID]: "Auditor User",
        [MEMBER_UID]: "Member User",
      },
      jobsQuotaPerDay: 100,
      gbQuotaPerMonth: 500,
      concurrentJobsLimit: 10,
      usedGbThisMonth: 12.5,
      maxRetries: 3,
      createdAt: created,
      updatedAt: created,
    });
  });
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

test("Unauthenticated users cannot read or write any collection", async () => {
  const unauthDb = testEnv.unauthenticatedContext().firestore();
  await assertFails(unauthDb.collection("orgs").get());
  await assertFails(unauthDb.collection("users").doc(ADMIN_UID).get());
  await assertFails(
    unauthDb.collection("users").doc(ADMIN_UID).set({
      userId: ADMIN_UID,
      email: "a@b.com",
      displayName: "Anon",
      createdAt: pastDate(),
      updatedAt: pastDate(),
    })
  );
});

test("Owner-only user profile and devices isolation + ghost field rejection", async () => {
  const adminDb = testEnv.authenticatedContext(ADMIN_UID).firestore();
  const outsiderDb = testEnv.authenticatedContext(OUTSIDER_UID).firestore();
  const now = pastDate();

  await assertSucceeds(
    adminDb.collection("users").doc(ADMIN_UID).set({
      userId: ADMIN_UID,
      email: "admin@nebula.io",
      displayName: "Mohamed",
      twoFactorEnabled: true,
      createdAt: now,
      updatedAt: now,
    })
  );

  // Outsider cannot read or write Admin's profile
  await assertFails(outsiderDb.collection("users").doc(ADMIN_UID).get());
  await assertFails(
    outsiderDb.collection("users").doc(ADMIN_UID).update({ displayName: "Pwned" })
  );

  // Shadow update with ghost field must fail
  await assertFails(
    adminDb.collection("users").doc(ADMIN_UID).update({
      isSuperAdmin: true,
      updatedAt: pastDate(1000),
    })
  );

  // Device registration & isolation
  await assertSucceeds(
    adminDb.collection("users").doc(ADMIN_UID).collection("devices").doc("dev_1").set({
      userId: ADMIN_UID,
      deviceName: "Pixel 9 Pro",
      deviceModel: "Google Pixel 9 Pro",
      osVersion: "Android 16",
      revoked: false,
      firstSeenAt: now,
      lastSeenAt: now,
      createdAt: now,
      updatedAt: now,
    })
  );
  await assertSucceeds(
    adminDb.collection("users").doc(ADMIN_UID).collection("devices").get()
  );
  await assertFails(
    outsiderDb.collection("users").doc(ADMIN_UID).collection("devices").get()
  );
});

test("Organization create, filtered query alignment, and outsider denial", async () => {
  const adminDb = testEnv.authenticatedContext(ADMIN_UID).firestore();
  const outsiderDb = testEnv.authenticatedContext(OUTSIDER_UID).firestore();
  const now = pastDate();

  await assertSucceeds(
    adminDb.collection("orgs").doc("org_1").set({
      ownerId: ADMIN_UID,
      name: "Nebula Media",
      planId: "PERSONAL",
      memberUids: [ADMIN_UID],
      roles: { [ADMIN_UID]: "ORG_ADMIN" },
      memberNames: { [ADMIN_UID]: "Mohamed" },
      jobsQuotaPerDay: 20,
      gbQuotaPerMonth: 50,
      concurrentJobsLimit: 2,
      usedGbThisMonth: 0,
      maxRetries: 3,
      createdAt: now,
      updatedAt: now,
    })
  );

  // Filtered query matching allow list succeeds
  await assertSucceeds(
    adminDb.collection("orgs").where("memberUids", "array-contains", ADMIN_UID).get()
  );

  // Unfiltered query must fail
  await assertFails(adminDb.collection("orgs").get());
  await assertFails(
    outsiderDb.collection("orgs").where("memberUids", "array-contains", ADMIN_UID).get()
  );
});

test("Server TLS enforcement (rejects http://) and Org Admin only fleet control", async () => {
  await seedOrgWithRoles();
  const adminDb = testEnv.authenticatedContext(ADMIN_UID).firestore();
  const operatorDb = testEnv.authenticatedContext(OPERATOR_UID).firestore();
  const now = pastDate();

  const validServer = {
    orgId: "org_nebula",
    workspaceId: "ws_main",
    name: "Cairo Node 01",
    serverUrl: "https://cairo-01.nebula.internal",
    tags: ["gpu", "cairo"],
    status: "ONLINE",
    engineReady: true,
    ffmpegReady: true,
    pythonReady: true,
    diskFreeGb: 420.5,
    loadPercent: 18,
    activeJobsCount: 1,
    memberUids: [ADMIN_UID, OPERATOR_UID, VIEWER_UID, AUDITOR_UID, MEMBER_UID],
    lastHealthCheckAt: now,
    createdAt: now,
    updatedAt: now,
  };

  await assertSucceeds(
    adminDb.collection("orgs").doc("org_nebula").collection("servers").doc("srv_1").set(validServer)
  );

  // Cleartext HTTP server URL must be rejected
  await assertFails(
    adminDb.collection("orgs").doc("org_nebula").collection("servers").doc("srv_http").set({
      ...validServer,
      serverUrl: "http://insecure.example.com",
    })
  );

  // Operator cannot register or delete a server
  await assertFails(
    operatorDb.collection("orgs").doc("org_nebula").collection("servers").doc("srv_2").set(validServer)
  );
  await assertFails(
    operatorDb.collection("orgs").doc("org_nebula").collection("servers").doc("srv_1").delete()
  );
});

test("Role Matrix (Section 4.1): Viewer cannot create jobs; Member cannot cancel others; Auditor blocked from media jobs", async () => {
  await seedOrgWithRoles();
  const adminDb = testEnv.authenticatedContext(ADMIN_UID).firestore();
  const operatorDb = testEnv.authenticatedContext(OPERATOR_UID).firestore();
  const viewerDb = testEnv.authenticatedContext(VIEWER_UID).firestore();
  const auditorDb = testEnv.authenticatedContext(AUDITOR_UID).firestore();
  const memberDb = testEnv.authenticatedContext(MEMBER_UID).firestore();
  const now = pastDate();

  const makeJob = (userId, creatorName) => ({
    orgId: "org_nebula",
    workspaceId: "ws_main",
    userId,
    creatorName,
    url: "https://www.youtube.com/watch?v=dQw4w9WgXcQ",
    title: "Enterprise Keynote",
    kind: "VIDEO",
    format: "mp4",
    qualityPreset: "1080p HD",
    priority: "NORMAL",
    status: "QUEUED",
    progressPercent: 0,
    speedMbps: 0,
    etaSeconds: 0,
    sizeMb: 0,
    attempts: 0,
    maxAttempts: 3,
    extractVocals: false,
    fastMode: false,
    audioKbps: 192,
    scheduleMode: "IMMEDIATE",
    requiredTags: ["gpu"],
    readableUids: [ADMIN_UID, OPERATOR_UID, VIEWER_UID, userId],
    timeline: ["Created"],
    createdAt: now,
    updatedAt: now,
  });

  // Member creates own job
  await assertSucceeds(
    memberDb.collection("orgs").doc("org_nebula").collection("jobs").doc("job_member").set(
      makeJob(MEMBER_UID, "Member User")
    )
  );

  // Admin creates a job
  await assertSucceeds(
    adminDb.collection("orgs").doc("org_nebula").collection("jobs").doc("job_admin").set(
      makeJob(ADMIN_UID, "Admin User")
    )
  );

  // Viewer CANNOT create a job (Acceptance Criteria #2)
  await assertFails(
    viewerDb.collection("orgs").doc("org_nebula").collection("jobs").doc("job_viewer").set(
      makeJob(VIEWER_UID, "Viewer User")
    )
  );

  // Auditor CANNOT create or get a media job
  await assertFails(
    auditorDb.collection("orgs").doc("org_nebula").collection("jobs").doc("job_auditor").set(
      makeJob(AUDITOR_UID, "Auditor User")
    )
  );
  await assertFails(
    auditorDb.collection("orgs").doc("org_nebula").collection("jobs").doc("job_member").get()
  );

  // Member CANNOT cancel Admin's job, while Operator CAN
  await assertFails(
    memberDb.collection("orgs").doc("org_nebula").collection("jobs").doc("job_admin").update({
      status: "CANCELLED",
      updatedAt: pastDate(1000),
    })
  );
  await assertSucceeds(
    operatorDb.collection("orgs").doc("org_nebula").collection("jobs").doc("job_admin").update({
      status: "CANCELLED",
      updatedAt: pastDate(1000),
    })
  );
});

test("Audit log is strictly append-only (update/delete forbidden) and restricted to Admin & Auditor", async () => {
  await seedOrgWithRoles();
  const adminDb = testEnv.authenticatedContext(ADMIN_UID).firestore();
  const auditorDb = testEnv.authenticatedContext(AUDITOR_UID).firestore();
  const operatorDb = testEnv.authenticatedContext(OPERATOR_UID).firestore();
  const now = pastDate();

  await assertSucceeds(
    operatorDb.collection("orgs").doc("org_nebula").collection("auditEvents").doc("evt_1").set({
      orgId: "org_nebula",
      actorId: OPERATOR_UID,
      actorName: "Operator User",
      action: "JOB_CREATED",
      target: "job_1",
      deviceInfo: "Pixel 9 Pro",
      auditViewerUids: [ADMIN_UID, AUDITOR_UID],
      createdAt: now,
    })
  );

  // Admin and Auditor can list audit log
  await assertSucceeds(
    auditorDb.collection("orgs").doc("org_nebula").collection("auditEvents")
      .where("auditViewerUids", "array-contains", AUDITOR_UID).get()
  );
  await assertSucceeds(
    adminDb.collection("orgs").doc("org_nebula").collection("auditEvents")
      .where("auditViewerUids", "array-contains", ADMIN_UID).get()
  );

  // Operator cannot read audit log
  await assertFails(
    operatorDb.collection("orgs").doc("org_nebula").collection("auditEvents").doc("evt_1").get()
  );

  // Append-only: Admin CANNOT update or delete an audit event
  await assertFails(
    adminDb.collection("orgs").doc("org_nebula").collection("auditEvents").doc("evt_1").update({
      action: "TAMPERED",
    })
  );
  await assertFails(
    adminDb.collection("orgs").doc("org_nebula").collection("auditEvents").doc("evt_1").delete()
  );
});

test("Invitations prevent unverified email spoofing and role escalation", async () => {
  await seedOrgWithRoles();
  const adminDb = testEnv.authenticatedContext(ADMIN_UID).firestore();
  const inviteeDb = testEnv.authenticatedContext(OUTSIDER_UID, {
    email: "newuser@nebula.io",
    email_verified: true,
  }).firestore();
  const unverifiedDb = testEnv.authenticatedContext(OUTSIDER_UID, {
    email: "newuser@nebula.io",
    email_verified: false,
  }).firestore();
  const now = pastDate();

  await assertSucceeds(
    adminDb.collection("invites").doc("inv_1").set({
      orgId: "org_nebula",
      orgName: "Nebula Studio",
      email: "newuser@nebula.io",
      role: "VIEWER",
      invitedByUid: ADMIN_UID,
      invitedByName: "Admin User",
      status: "PENDING",
      adminUids: [ADMIN_UID],
      expiresAt: futureDate(),
      createdAt: now,
      updatedAt: now,
    })
  );

  // Unverified email cannot read or accept invite
  await assertFails(unverifiedDb.collection("invites").doc("inv_1").get());

  // Verified invitee cannot escalate themselves to ORG_ADMIN when invited as VIEWER
  await assertFails(
    inviteeDb.collection("orgs").doc("org_nebula").update({
      memberUids: [ADMIN_UID, OPERATOR_UID, VIEWER_UID, AUDITOR_UID, MEMBER_UID, OUTSIDER_UID],
      roles: {
        [ADMIN_UID]: "ORG_ADMIN",
        [OPERATOR_UID]: "OPERATOR",
        [VIEWER_UID]: "VIEWER",
        [AUDITOR_UID]: "AUDITOR",
        [MEMBER_UID]: "MEMBER",
        [OUTSIDER_UID]: "ORG_ADMIN",
      },
      memberNames: {
        [ADMIN_UID]: "Admin User",
        [OPERATOR_UID]: "Operator User",
        [VIEWER_UID]: "Viewer User",
        [AUDITOR_UID]: "Auditor User",
        [MEMBER_UID]: "Member User",
        [OUTSIDER_UID]: "New User",
      },
      lastAcceptedInviteId: "inv_1",
      updatedAt: pastDate(1000),
    })
  );

  // Verified invitee CAN join with exact VIEWER role and mark invite ACCEPTED
  await assertSucceeds(
    inviteeDb.collection("orgs").doc("org_nebula").update({
      memberUids: [ADMIN_UID, OPERATOR_UID, VIEWER_UID, AUDITOR_UID, MEMBER_UID, OUTSIDER_UID],
      roles: {
        [ADMIN_UID]: "ORG_ADMIN",
        [OPERATOR_UID]: "OPERATOR",
        [VIEWER_UID]: "VIEWER",
        [AUDITOR_UID]: "AUDITOR",
        [MEMBER_UID]: "MEMBER",
        [OUTSIDER_UID]: "VIEWER",
      },
      memberNames: {
        [ADMIN_UID]: "Admin User",
        [OPERATOR_UID]: "Operator User",
        [VIEWER_UID]: "Viewer User",
        [AUDITOR_UID]: "Auditor User",
        [MEMBER_UID]: "Member User",
        [OUTSIDER_UID]: "New User",
      },
      lastAcceptedInviteId: "inv_1",
      updatedAt: pastDate(1000),
    })
  );
  await assertSucceeds(
    inviteeDb.collection("invites").doc("inv_1").update({
      status: "ACCEPTED",
      updatedAt: pastDate(500),
    })
  );
});
