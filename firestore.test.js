const test = require('node:test');
const assert = require('node:assert/strict');
const fs = require('node:fs');
const {
  initializeTestEnvironment,
  assertFails,
  assertSucceeds
} = require('@firebase/rules-unit-testing');
const {
  doc,
  getDoc,
  setDoc,
  updateDoc,
  writeBatch,
  collection,
  query,
  where,
  getDocs,
  serverTimestamp
} = require('firebase/firestore');

const PROJECT_ID = 'gen-lang-client-0776240050';
const DATABASE_ID = 'ai-studio-android-myscreen-d38e6b7b-ddf5-4a63-a05c-b374a761caaa';

function pairId(a, b) {
  return a < b ? `${a}_${b}` : `${b}_${a}`;
}

test('Community Firestore security rules', async (t) => {
  const testEnv = await initializeTestEnvironment({
    projectId: PROJECT_ID,
    firestore: {
      rules: fs.readFileSync('firestore.rules', 'utf8'),
      host: '127.0.0.1',
      port: 8085
    }
  });

  t.after(async () => {
    await testEnv.cleanup();
  });

  await testEnv.clearFirestore();

  const alice = testEnv.authenticatedContext('alice_uid').firestore(DATABASE_ID);
  const bob = testEnv.authenticatedContext('bob_uid').firestore(DATABASE_ID);
  const eve = testEnv.authenticatedContext('eve_uid').firestore(DATABASE_ID);
  const anon = testEnv.unauthenticatedContext().firestore(DATABASE_ID);

  // 1. Unauthenticated access denied
  await assertFails(getDoc(doc(anon, 'community_profiles', 'alice_uid')));

  // 2. Profiles: visible vs hidden
  await assertSucceeds(setDoc(doc(alice, 'community_profiles', 'alice_uid'), {
    uid: 'alice_uid',
    displayName: 'Alice',
    displayNameLower: 'alice',
    visibility: 'visible',
    bio: 'Telugu reader',
    language: 'te',
    createdAt: serverTimestamp(),
    updatedAt: serverTimestamp()
  }));

  await assertSucceeds(setDoc(doc(bob, 'community_profiles', 'bob_uid'), {
    uid: 'bob_uid',
    displayName: 'Bob',
    displayNameLower: 'bob',
    visibility: 'hidden',
    bio: 'Private learner',
    language: 'en',
    createdAt: serverTimestamp(),
    updatedAt: serverTimestamp()
  }));

  // Visible profile readable by other signed-in users
  await assertSucceeds(getDoc(doc(bob, 'community_profiles', 'alice_uid')));
  // Hidden profile NOT readable by others, only owner
  await assertFails(getDoc(doc(alice, 'community_profiles', 'bob_uid')));
  await assertSucceeds(getDoc(doc(bob, 'community_profiles', 'bob_uid')));
  // List query filtered to visible succeeds
  await assertSucceeds(getDocs(query(collection(eve, 'community_profiles'), where('visibility', '==', 'visible'))));

  // 3. No message or call allowed BEFORE acceptance
  const abPair = pairId('alice_uid', 'bob_uid');
  await assertFails(setDoc(doc(alice, 'conversations', abPair, 'messages', 'm1'), {
    senderUid: 'alice_uid',
    recipientUid: 'bob_uid',
    memberUids: ['alice_uid', 'bob_uid'],
    type: 'text',
    text: 'Hello without permission',
    createdAt: serverTimestamp()
  }));
  await assertFails(setDoc(doc(alice, 'calls', 'c1'), {
    pairId: abPair,
    callerUid: 'alice_uid',
    calleeUid: 'bob_uid',
    callerName: 'Alice',
    calleeName: 'Bob',
    memberUids: ['alice_uid', 'bob_uid'],
    callType: 'voice',
    status: 'ringing',
    cameraOn: false,
    micMuted: false,
    createdAt: serverTimestamp(),
    updatedAt: serverTimestamp()
  }));

  // 4. Send contact request -> accept in batch creates connection
  await assertSucceeds(setDoc(doc(alice, 'contact_requests', 'alice_uid_bob_uid'), {
    fromUid: 'alice_uid',
    toUid: 'bob_uid',
    fromName: 'Alice',
    toName: 'Bob',
    memberUids: ['alice_uid', 'bob_uid'],
    status: 'pending',
    createdAt: serverTimestamp(),
    updatedAt: serverTimestamp()
  }));

  // Sender cannot accept their own request
  await assertFails(updateDoc(doc(alice, 'contact_requests', 'alice_uid_bob_uid'), {
    status: 'accepted',
    updatedAt: serverTimestamp()
  }));

  // Recipient accepts request + creates connection atomically
  const batch = writeBatch(bob);
  batch.update(doc(bob, 'contact_requests', 'alice_uid_bob_uid'), {
    status: 'accepted',
    updatedAt: serverTimestamp()
  });
  batch.set(doc(bob, 'connections', abPair), {
    userAUid: 'alice_uid',
    userBUid: 'bob_uid',
    userAName: 'Alice',
    userBName: 'Bob',
    memberUids: ['alice_uid', 'bob_uid'],
    status: 'accepted',
    createdAt: serverTimestamp(),
    updatedAt: serverTimestamp()
  });
  await assertSucceeds(batch.commit());

  // 5. After acceptance: messages and calls succeed for members, denied for outsider Eve
  await assertSucceeds(setDoc(doc(alice, 'conversations', abPair, 'messages', 'm2'), {
    senderUid: 'alice_uid',
    recipientUid: 'bob_uid',
    memberUids: ['alice_uid', 'bob_uid'],
    type: 'text',
    text: 'Namaste Bob!',
    createdAt: serverTimestamp()
  }));
  await assertFails(getDoc(doc(eve, 'conversations', abPair, 'messages', 'm2')));

  await assertSucceeds(setDoc(doc(bob, 'calls', 'call_ab_1'), {
    pairId: abPair,
    callerUid: 'bob_uid',
    calleeUid: 'alice_uid',
    callerName: 'Bob',
    calleeName: 'Alice',
    memberUids: ['alice_uid', 'bob_uid'],
    callType: 'video',
    status: 'ringing',
    cameraOn: true,
    micMuted: false,
    createdAt: serverTimestamp(),
    updatedAt: serverTimestamp()
  }));
  await assertFails(getDoc(doc(eve, 'calls', 'call_ab_1')));

  // 6. Block stops further messages & report succeeds
  await assertSucceeds(setDoc(doc(bob, 'blocks', 'bob_uid_alice_uid'), {
    blockerUid: 'bob_uid',
    blockedUid: 'alice_uid',
    reason: 'Spam',
    createdAt: serverTimestamp()
  }));
  await assertFails(setDoc(doc(alice, 'conversations', abPair, 'messages', 'm3'), {
    senderUid: 'alice_uid',
    recipientUid: 'bob_uid',
    memberUids: ['alice_uid', 'bob_uid'],
    type: 'text',
    text: 'After block',
    createdAt: serverTimestamp()
  }));
  await assertSucceeds(setDoc(doc(bob, 'reports', 'rep_1'), {
    reporterUid: 'bob_uid',
    reportedUid: 'alice_uid',
    reason: 'Spam',
    details: 'Repeated messages',
    createdAt: serverTimestamp()
  }));
});
