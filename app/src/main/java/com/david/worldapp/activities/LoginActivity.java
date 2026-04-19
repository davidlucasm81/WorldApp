package com.david.worldapp.activities;

import android.content.Intent;
import android.os.Bundle;
import android.util.Log;
import android.view.View;
import android.widget.Toast;

import androidx.annotation.NonNull;
import androidx.appcompat.app.AppCompatActivity;
import androidx.credentials.CredentialManager;
import androidx.credentials.CredentialManagerCallback;
import androidx.credentials.GetCredentialRequest;
import androidx.credentials.GetCredentialResponse;
import androidx.credentials.exceptions.GetCredentialException;

import com.david.worldapp.R;
import com.david.worldapp.api.FirebaseAPI;
import com.david.worldapp.databinding.ActivityLoginBinding;
import com.google.android.libraries.identity.googleid.GetGoogleIdOption;
import com.google.android.libraries.identity.googleid.GoogleIdTokenCredential;
import com.google.firebase.auth.AuthCredential;
import com.google.firebase.auth.GoogleAuthProvider;

import java.security.SecureRandom;
import java.util.Base64;

public class LoginActivity extends AppCompatActivity {

    private static final String TAG = "LoginActivity";

    private ActivityLoginBinding binding;
    private FirebaseAPI firebaseApi;
    private CredentialManager credentialManager;

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        binding = ActivityLoginBinding.inflate(getLayoutInflater());
        setContentView(binding.getRoot());

        // Inicializar Firebase API
        firebaseApi = FirebaseAPI.getInstance();

        // Inicializar Credential Manager (reemplaza a Identity One Tap)
        credentialManager = CredentialManager.create(this);

        // Click listener del botón
        binding.btnGoogleSignIn.setOnClickListener(v -> signInWithGoogle());
    }

    @Override
    protected void onStart() {
        super.onStart();
        // Si el usuario ya está autenticado, ir directamente al MainActivity
        com.google.firebase.auth.FirebaseUser currentUser = firebaseApi.getCurrentUser();
        if (currentUser != null) {
            Log.d(TAG, "Usuario ya autenticado: " + currentUser.getDisplayName());
            navigateToMain();
        }
    }

    /**
     * Lanza el flujo de inicio de sesión con Google usando Credential Manager
     */
    private void signInWithGoogle() {
        showLoading(true);

        GetGoogleIdOption googleIdOption = new GetGoogleIdOption.Builder()
                .setFilterByAuthorizedAccounts(false)
                .setServerClientId(getString(R.string.default_web_client_id))
                .setAutoSelectEnabled(false)
                .setNonce(generateNonce())
                .build();

        GetCredentialRequest request = new GetCredentialRequest.Builder()
                .addCredentialOption(googleIdOption)
                .build();

        credentialManager.getCredentialAsync(this, request, null, Runnable::run, new CredentialManagerCallback<GetCredentialResponse, GetCredentialException>() {
            @Override
            public void onResult(GetCredentialResponse result) {
                handleSignInResponse(result);
            }

            @Override
            public void onError(@NonNull GetCredentialException e) {
                Log.e(TAG, "Error en Credential Manager", e);
                runOnUiThread(() -> {
                    showLoading(false);
                    Toast.makeText(LoginActivity.this, "Error al iniciar sesión.", Toast.LENGTH_SHORT).show();
                });
            }
        });
    }

    private void handleSignInResponse(GetCredentialResponse result) {
        if (result.getCredential() instanceof androidx.credentials.CustomCredential &&
                result.getCredential().getType().equals(GoogleIdTokenCredential.TYPE_GOOGLE_ID_TOKEN_CREDENTIAL)) {
            GoogleIdTokenCredential googleIdTokenCredential = GoogleIdTokenCredential.createFrom(result.getCredential().getData());
            String idToken = googleIdTokenCredential.getIdToken();
            runOnUiThread(() -> firebaseAuthWithGoogle(idToken));
        } else {
            Log.e(TAG, "Tipo de credencial no soportado");
            runOnUiThread(() -> {
                showLoading(false);
                Toast.makeText(LoginActivity.this, "Error de autenticación.", Toast.LENGTH_SHORT).show();
            });
        }
    }

    private String generateNonce() {
        byte[] bytes = new byte[16];
        new SecureRandom().nextBytes(bytes);
        return Base64.getUrlEncoder().withoutPadding().encodeToString(bytes);
    }

    // El manejo del resultado ahora se hace en el launcher usando SignInCredential (One Tap / Identity API)

    /**
     * Autentica al usuario en Firebase usando la credencial de Google
     */
    private void firebaseAuthWithGoogle(String idToken) {
        AuthCredential credential = GoogleAuthProvider.getCredential(idToken, null);

        firebaseApi.signInWithCredential(credential)
                .addOnCompleteListener(this, task -> {
                    if (task.isSuccessful()) {
                        com.google.firebase.auth.FirebaseUser user = firebaseApi.getCurrentUser();
                        if (user != null) {
                            Log.d(TAG, "Firebase Auth exitoso: " + user.getDisplayName());
                            // Primera vez o regreso — guardamos/actualizamos el perfil en Firestore
                            saveUserToFirestore(user);
                        }
                    } else {
                        Log.e(TAG, "Firebase Auth falló", task.getException());
                        showLoading(false);
                        Toast.makeText(this,
                                "Error de autenticación. Comprueba tu conexión.",
                                Toast.LENGTH_LONG).show();
                    }
                });
    }

    /**
     * Guarda o actualiza el perfil del usuario en Firestore
     * Colección: users/{uid}
     */
    private void saveUserToFirestore(com.google.firebase.auth.FirebaseUser user) {
        firebaseApi.saveUserToFirestore(user)
                .addOnSuccessListener(aVoid -> {
                    Log.d(TAG, "Perfil guardado en Firestore.");
                    showLoading(false);
                    navigateToMain();
                })
                .addOnFailureListener(e -> {
                    Log.e(TAG, "Error guardando perfil en Firestore", e);
                    // Navegamos igualmente, los datos de Firestore no son bloqueantes aquí
                    showLoading(false);
                    navigateToMain();
                });
    }

    /**
     * Navega a MainActivity cerrando la pila de actividades
     */
    private void navigateToMain() {
        Intent intent = new Intent(LoginActivity.this, MainActivity.class);
        // Limpia la pila para que el back no regrese al login
        intent.setFlags(Intent.FLAG_ACTIVITY_NEW_TASK | Intent.FLAG_ACTIVITY_CLEAR_TASK);
        startActivity(intent);
        // Animación suave de transición
        overridePendingTransition(android.R.anim.fade_in, android.R.anim.fade_out);
        finish();
    }

    /**
     * Muestra u oculta el indicador de carga y el botón
     */
    private void showLoading(boolean loading) {
        binding.progressBar.setVisibility(loading ? View.VISIBLE : View.GONE);
        binding.btnGoogleSignIn.setEnabled(!loading);
        binding.btnGoogleSignIn.setAlpha(loading ? 0.6f : 1.0f);
    }
}