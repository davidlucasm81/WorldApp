package com.david.worldapp.activities;

import android.os.Bundle;
import android.widget.Toast;

import androidx.appcompat.app.AppCompatActivity;

import com.david.worldapp.api.FirebaseAPI;
import com.david.worldapp.databinding.ActivityVisitDetailBinding;
import com.google.firebase.firestore.DocumentReference;

public class VisitDetailActivity extends AppCompatActivity {

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        ActivityVisitDetailBinding binding = ActivityVisitDetailBinding.inflate(getLayoutInflater());
        setContentView(binding.getRoot());

        String visitId = getIntent().getStringExtra("visitId");

        if (visitId == null) {
            Toast.makeText(this, "Visita no encontrada", Toast.LENGTH_SHORT).show();
            finish();
            return;
        }

        FirebaseAPI firebaseApi = FirebaseAPI.getInstance();
        DocumentReference docRef = firebaseApi.getVisitDocument(visitId);

        if (docRef == null) {
            Toast.makeText(this, "Usuario no autenticado", Toast.LENGTH_SHORT).show();
            finish();
            return;
        }

        docRef.get()
                .addOnSuccessListener(doc -> {
                    if (doc.exists()) {
                        // Compatibilidad: si el documento viene del modelo antiguo puede tener "placeName"/"placeAddress",
                        // si viene del nuevo modelo tiene "city"/"country"/"extraInfo".
                        String title = doc.getString("placeName");
                        if (title == null) {
                            String city = doc.getString("city");
                            String country = doc.getString("country");
                            title = city != null ? (city + (country != null ? ", " + country : "")) : "";
                        }
                        binding.tvVisitTitle.setText(title);

                        String desc = doc.getString("placeAddress");
                        if (desc == null) {
                            String country = doc.getString("country");
                            String extra = doc.getString("extraInfo");
                            desc = country != null ? country : "";
                            if (extra != null && !extra.isEmpty()) {
                                desc = desc.isEmpty() ? extra : (desc + " - " + extra);
                            }
                        }
                        binding.tvVisitDesc.setText(desc);
                    } else {
                        Toast.makeText(this, "Visita no existe.", Toast.LENGTH_SHORT).show();
                        finish();
                    }
                })
                .addOnFailureListener(e -> {
                    Toast.makeText(this, "Error cargando detalle", Toast.LENGTH_SHORT).show();
                    finish();
                });
    }
}


