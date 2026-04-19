package com.david.worldapp.api;

import com.david.worldapp.models.Visit;
import com.google.android.gms.tasks.Task;
import com.google.firebase.auth.AuthCredential;
import com.google.firebase.auth.AuthResult;
import com.google.firebase.auth.FirebaseAuth;
import com.google.firebase.auth.FirebaseUser;
import com.google.firebase.firestore.CollectionReference;
import com.google.firebase.firestore.DocumentReference;
import com.google.firebase.firestore.FieldValue;
import com.google.firebase.firestore.FirebaseFirestore;
import com.google.firebase.firestore.FirebaseFirestoreSettings;
import com.google.firebase.firestore.Query;
import com.google.firebase.firestore.QuerySnapshot;
import com.google.firebase.firestore.SetOptions;

import java.util.Calendar;
import java.util.HashMap;
import java.util.Map;

public class FirebaseAPI {

    private static FirebaseAPI instance;
    private final FirebaseFirestore db;
    private final FirebaseAuth mAuth;

    private FirebaseAPI() {
        db = FirebaseFirestore.getInstance();
        FirebaseFirestoreSettings settings = new FirebaseFirestoreSettings.Builder()
                .setPersistenceEnabled(true)
                .build();
        db.setFirestoreSettings(settings);
        mAuth = FirebaseAuth.getInstance();
    }

    public static synchronized FirebaseAPI getInstance() {
        if (instance == null) {
            instance = new FirebaseAPI();
        }
        return instance;
    }

    public FirebaseUser getCurrentUser() {
        return mAuth.getCurrentUser();
    }

    public String getUid() {
        FirebaseUser user = getCurrentUser();
        return user != null ? user.getUid() : null;
    }

    public CollectionReference getVisitsCollection() {
        String uid = getUid();
        if (uid == null) return null;
        return db.collection("users").document(uid).collection("visits");
    }

    public Query getVisitsForDateQuery(Calendar calendar) {
        CollectionReference visitsRef = getVisitsCollection();
        if (visitsRef == null) return null;

        Calendar startOfDay = (Calendar) calendar.clone();
        startOfDay.set(Calendar.HOUR_OF_DAY, 0);
        startOfDay.set(Calendar.MINUTE, 0);
        startOfDay.set(Calendar.SECOND, 0);
        startOfDay.set(Calendar.MILLISECOND, 0);

        Calendar endOfDay = (Calendar) calendar.clone();
        endOfDay.set(Calendar.HOUR_OF_DAY, 23);
        endOfDay.set(Calendar.MINUTE, 59);
        endOfDay.set(Calendar.SECOND, 59);
        endOfDay.set(Calendar.MILLISECOND, 999);

        return visitsRef.whereGreaterThanOrEqualTo("timestamp", startOfDay.getTime())
                .whereLessThanOrEqualTo("timestamp", endOfDay.getTime())
                .orderBy("timestamp");
    }

    public Task<QuerySnapshot> getAllVisits() {
        CollectionReference visitsRef = getVisitsCollection();
        if (visitsRef == null) return null;
        return visitsRef.get();
    }

    public Task<DocumentReference> addVisit(Visit visit) {
        CollectionReference visitsRef = getVisitsCollection();
        if (visitsRef == null) return null;
        return visitsRef.add(visit);
    }

    public DocumentReference getVisitDocument(String visitId) {
        CollectionReference visitsRef = getVisitsCollection();
        if (visitsRef == null) return null;
        return visitsRef.document(visitId);
    }

    public Task<AuthResult> signInWithCredential(AuthCredential credential) {
        return mAuth.signInWithCredential(credential);
    }

    public Task<Void> saveUserToFirestore(FirebaseUser user) {
        Map<String, Object> userData = new HashMap<>();
        userData.put("uid", user.getUid());
        userData.put("name", user.getDisplayName());
        userData.put("email", user.getEmail());
        userData.put("photoUrl", user.getPhotoUrl() != null ? user.getPhotoUrl().toString() : null);
        userData.put("lastLogin", FieldValue.serverTimestamp());

        return db.collection("users")
                .document(user.getUid())
                .set(userData, SetOptions.merge());
    }

    public void signOut() {
        mAuth.signOut();
    }
}
