const {
  initializeTestEnvironment,
  assertFails,
  assertSucceeds,
} = require("@firebase/rules-unit-testing");
const { test, before, after, beforeEach } = require("node:test");
const fs = require("node:fs");

let testEnv;
const PROJECT_ID = process.env.GCP_PROJECT || "demo-no-project";
const ALICE_UID = "alice_karsiyaka_1";
const ALICE_EMAIL = "alice@example.com";
const BOB_UID = "bob_izmir_2";
const BOB_EMAIL = "bob@example.com";
const EVE_UID = "eve_intruder_3";
const EVE_EMAIL = "eve@example.com";

const [emulatorHost, emulatorPortStr] = (process.env.FIRESTORE_EMULATOR_HOST || "127.0.0.1:8085").split(":");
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

test("Unauthenticated users cannot read or write any collection", async () => {
  const unauth = testEnv.unauthenticatedContext().firestore();
  await assertFails(unauth.collection("users").doc(ALICE_UID).collection("lists").get());
  await assertFails(unauth.collection("sharedLists").get());
  await assertFails(unauth.collection("userProfiles").doc(ALICE_EMAIL).get());
});

test("Owner can create, update, and list private shopping lists and items matching Kotlin payloads", async () => {
  const alice = testEnv.authenticatedContext(ALICE_UID, { email: ALICE_EMAIL }).firestore();
  const past = new Date(Date.now() - 5000);
  const now = new Date(Date.now() - 1000);

  await assertSucceeds(
    alice.collection("users").doc(ALICE_UID).collection("lists").doc("list_1").set({
      userId: ALICE_UID,
      name: "Haftalık Market",
      createdAt: past,
      updatedAt: past,
    })
  );

  await assertFails(
    alice.collection("users").doc(ALICE_UID).collection("lists").doc("list_bad").set({
      id: "list_bad",
      userId: ALICE_UID,
      name: "Bad",
      createdAt: past,
      updatedAt: past,
    })
  );

  await assertSucceeds(
    alice.collection("users").doc(ALICE_UID).collection("lists").doc("list_1").update({
      name: "Aylık Market",
      updatedAt: now,
    })
  );

  await assertSucceeds(
    alice.collection("users").doc(ALICE_UID).collection("items").doc("item_1").set({
      userId: ALICE_UID,
      listId: "list_1",
      name: "Tam Yağlı Süt",
      category: "SUT",
      quantity: 2,
      unit: "L",
      checked: false,
      createdAt: past,
      updatedAt: past,
    })
  );

  await assertSucceeds(
    alice.collection("users").doc(ALICE_UID).collection("items").doc("item_1").update({
      migrosPrice: 44.5,
      migrosSource: "MARKET_FIYATI",
      gurmarPrice: 41.9,
      gurmarSource: "AI_ESTIMATE",
      carrefourPrice: 43.25,
      carrefourSource: "MARKET_FIYATI",
      updatedAt: now,
    })
  );

  await assertFails(
    alice.collection("users").doc(ALICE_UID).collection("items").doc("item_1").update({
      migrosSource: "HACKED",
      updatedAt: now,
    })
  );
});

test("UserProfiles directory is get-only (no enumeration) and owner-write only", async () => {
  const alice = testEnv.authenticatedContext(ALICE_UID, { email: ALICE_EMAIL }).firestore();
  const bob = testEnv.authenticatedContext(BOB_UID, { email: BOB_EMAIL }).firestore();
  const now = new Date(Date.now() - 1000);

  // Alice writes her own profile
  await assertSucceeds(
    alice.collection("userProfiles").doc(ALICE_EMAIL).set({
      uid: ALICE_UID,
      email: ALICE_EMAIL,
      displayName: "Alice",
      updatedAt: now,
    })
  );

  // Alice cannot spoof Bob's profile
  await assertFails(
    alice.collection("userProfiles").doc(BOB_EMAIL).set({
      uid: ALICE_UID,
      email: BOB_EMAIL,
      displayName: "Spoof",
      updatedAt: now,
    })
  );

  // Bob can get Alice's profile by exact email
  await assertSucceeds(bob.collection("userProfiles").doc(ALICE_EMAIL).get());

  // Nobody can list/enumerate userProfiles
  await assertFails(bob.collection("userProfiles").get());
});

test("Shared lists support real-time collaboration, pending email invites, leave, and block intruders", async () => {
  const alice = testEnv.authenticatedContext(ALICE_UID, { email: ALICE_EMAIL }).firestore();
  const bob = testEnv.authenticatedContext(BOB_UID, { email: BOB_EMAIL }).firestore();
  const eve = testEnv.authenticatedContext(EVE_UID, { email: EVE_EMAIL }).firestore();
  const past = new Date(Date.now() - 5000);
  const now = new Date(Date.now() - 1000);

  // Alice creates shared list inviting Bob by email (pending — Bob's uid not yet in memberUids)
  await assertSucceeds(
    alice.collection("sharedLists").doc("shared_1").set({
      ownerUid: ALICE_UID,
      ownerEmail: ALICE_EMAIL,
      name: "Aile Market Listesi",
      memberUids: [ALICE_UID],
      sharedEmails: [BOB_EMAIL],
      createdAt: past,
      updatedAt: past,
    })
  );

  // Alice adds item
  await assertSucceeds(
    alice.collection("sharedLists").doc("shared_1").collection("items").doc("s_item_1").set({
      userId: ALICE_UID,
      listId: "shared_1",
      name: "Salkım Domates",
      category: "MANAV",
      quantity: 1.5,
      unit: "kg",
      checked: false,
      updatedByEmail: ALICE_EMAIL,
      createdAt: past,
      updatedAt: past,
    })
  );

  // Bob sees the shared list via sharedEmails query
  await assertSucceeds(
    bob.collection("sharedLists").where("sharedEmails", "array-contains", BOB_EMAIL).get()
  );

  // Bob claims membership (appends only his own UID)
  await assertSucceeds(
    bob.collection("sharedLists").doc("shared_1").update({
      memberUids: [ALICE_UID, BOB_UID],
      updatedAt: now,
    })
  );

  // Bob reads and updates shared item (checks it off and updates price)
  await assertSucceeds(
    bob.collection("sharedLists").doc("shared_1").collection("items").get()
  );
  await assertSucceeds(
    bob.collection("sharedLists").doc("shared_1").collection("items").doc("s_item_1").update({
      checked: true,
      migrosPrice: 54.9,
      migrosSource: "MANUAL",
      updatedByEmail: BOB_EMAIL,
      updatedAt: now,
    })
  );

  // Bob can add his own item
  await assertSucceeds(
    bob.collection("sharedLists").doc("shared_1").collection("items").doc("s_item_2").set({
      userId: BOB_UID,
      listId: "shared_1",
      name: "Ekmek",
      category: "FIRIN",
      quantity: 2,
      unit: "adet",
      checked: false,
      updatedByEmail: BOB_EMAIL,
      createdAt: now,
      updatedAt: now,
    })
  );

  // Eve (intruder) is strictly denied reading or writing the shared list or its items
  await assertFails(eve.collection("sharedLists").doc("shared_1").get());
  await assertFails(eve.collection("sharedLists").doc("shared_1").collection("items").get());
  await assertFails(
    eve.collection("sharedLists").doc("shared_1").update({
      name: "Hacked",
      updatedAt: now,
    })
  );

  // Bob cannot delete Alice's shared list
  await assertFails(bob.collection("sharedLists").doc("shared_1").delete());

  // Bob can leave the shared list cleanly
  await assertSucceeds(
    bob.collection("sharedLists").doc("shared_1").update({
      memberUids: [ALICE_UID],
      sharedEmails: [],
      updatedAt: now,
    })
  );

  // Once removed, Bob loses access immediately
  await assertFails(bob.collection("sharedLists").doc("shared_1").get());
  await assertFails(bob.collection("sharedLists").doc("shared_1").collection("items").get());

  // Owner can delete the shared list
  await assertSucceeds(alice.collection("sharedLists").doc("shared_1").delete());
});

test("Cross-user access to private lists is strictly denied", async () => {
  await testEnv.withSecurityRulesDisabled(async (ctx) => {
    const bobDb = ctx.firestore();
    await bobDb.collection("users").doc(BOB_UID).collection("lists").doc("b_list").set({
      userId: BOB_UID,
      name: "Bob Özel",
      createdAt: new Date(Date.now() - 5000),
      updatedAt: new Date(Date.now() - 5000),
    });
  });

  const alice = testEnv.authenticatedContext(ALICE_UID, { email: ALICE_EMAIL }).firestore();
  await assertFails(alice.collection("users").doc(BOB_UID).collection("lists").get());
  await assertFails(alice.collection("users").doc(BOB_UID).collection("lists").doc("b_list").get());
});

test("Price history is append-only and settings validate bounds", async () => {
  const alice = testEnv.authenticatedContext(ALICE_UID, { email: ALICE_EMAIL }).firestore();
  const past = new Date(Date.now() - 5000);
  const now = new Date(Date.now() - 1000);

  await assertSucceeds(
    alice.collection("users").doc(ALICE_UID).collection("priceHistory").doc("ph_1").set({
      userId: ALICE_UID,
      itemName: "Zeytinyağı",
      storeKey: "gurmar",
      unit: "L",
      price: 385.0,
      source: "MARKET_FIYATI",
      createdAt: past,
    })
  );

  await assertSucceeds(
    alice.collection("users").doc(ALICE_UID).collection("priceHistory").doc("ph_2").set({
      userId: ALICE_UID,
      itemName: "Zeytinyağı",
      storeKey: "carrefour",
      unit: "L",
      price: 392.0,
      source: "MARKET_FIYATI",
      createdAt: past,
    })
  );

  await assertFails(
    alice.collection("users").doc(ALICE_UID).collection("priceHistory").doc("ph_1").update({
      price: 100.0,
    })
  );

  await assertSucceeds(
    alice.collection("users").doc(ALICE_UID).collection("settings").doc("preferences").set({
      userId: ALICE_UID,
      fuelType: "GASOLINE",
      consumptionPer100Km: 7.2,
      fuelPricePerUnit: 46.5,
      trafficSlot: "NOW",
      createdAt: past,
      updatedAt: past,
    })
  );

  await assertFails(
    alice.collection("users").doc(ALICE_UID).collection("settings").doc("preferences").update({
      isAdmin: true,
      updatedAt: now,
    })
  );
});
