package com.david.worldapp.activities;

import android.content.Intent;
import android.os.Bundle;
import android.text.TextUtils;
import android.widget.SeekBar;
import android.widget.Toast;
import android.app.DatePickerDialog;
import android.app.TimePickerDialog;
import java.util.Calendar;
import java.util.Locale;
import java.text.SimpleDateFormat;

import androidx.activity.result.ActivityResultLauncher;
import androidx.activity.result.contract.ActivityResultContracts;
import androidx.annotation.Nullable;
import androidx.appcompat.app.AppCompatActivity;

import com.david.worldapp.R;
import com.david.worldapp.api.FirebaseAPI;
import com.david.worldapp.api.OpenMapAPI;
import com.david.worldapp.databinding.ActivityAddVisitBinding;
import com.david.worldapp.models.Visit;
import com.google.android.gms.tasks.Task;
import com.google.firebase.firestore.DocumentReference;

public class AddVisitActivity extends AppCompatActivity {

    private ActivityAddVisitBinding binding;
    private FirebaseAPI firebaseApi;
    private OpenMapAPI openMapApi;
    private ActivityResultLauncher<Intent> pickOnMapLauncher;

    private final Calendar selectedCalendar = Calendar.getInstance();
    private final SimpleDateFormat dateFormat = new SimpleDateFormat("dd/MM/yyyy", Locale.getDefault());
    private final SimpleDateFormat timeFormat = new SimpleDateFormat("HH:mm", Locale.getDefault());

    @Override
    protected void onCreate(@Nullable Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        binding = ActivityAddVisitBinding.inflate(getLayoutInflater());
        setContentView(binding.getRoot());

        binding.etDate.setText(dateFormat.format(selectedCalendar.getTime()));
        binding.etTime.setText(timeFormat.format(selectedCalendar.getTime()));

        binding.etDate.setOnClickListener(v -> showDatePicker());
        binding.etTime.setOnClickListener(v -> showTimePicker());

        firebaseApi = FirebaseAPI.getInstance();
        openMapApi = OpenMapAPI.getInstance(this);

        // Registrar launcher para recibir coordenadas desde MapPickActivity
        pickOnMapLauncher = registerForActivityResult(
                new ActivityResultContracts.StartActivityForResult(),
                result -> {
                    if (result == null || result.getData() == null) return;
                    Intent data = result.getData();
                    if (data.hasExtra("selected_lat") && data.hasExtra("selected_lon")) {
                        double lat = data.getDoubleExtra("selected_lat", Double.NaN);
                        double lon = data.getDoubleExtra("selected_lon", Double.NaN);
                        if (!Double.isNaN(lat) && !Double.isNaN(lon)) {
                            binding.etLatitude.setText(String.valueOf(lat));
                            binding.etLongitude.setText(String.valueOf(lon));
                            Toast.makeText(this, getString(R.string.msg_coords_selected), Toast.LENGTH_SHORT).show();
                            if (data.hasExtra("selected_city")) {
                                String c = data.getStringExtra("selected_city");
                                if (c != null && !c.isEmpty()) binding.etCity.setText(c);
                            }
                            if (data.hasExtra("selected_country")) {
                                String co = data.getStringExtra("selected_country");
                                if (co != null && !co.isEmpty()) binding.etCountry.setText(co);
                            }
                        }
                    }
                }
        );

        // Botón para abrir la nueva MapPickActivity en modo selección
        binding.btnPickOnMap.setOnClickListener(v -> {
            Intent intent = new Intent(this, MapPickActivity.class);
            pickOnMapLauncher.launch(intent);
        });

        binding.seekRating.setOnSeekBarChangeListener(new SeekBar.OnSeekBarChangeListener() {
            @Override
            public void onProgressChanged(SeekBar seekBar, int progress, boolean fromUser) {
                binding.tvRatingValue.setText(formatRatingText(progress));
            }

            @Override
            public void onStartTrackingTouch(SeekBar seekBar) { }

            @Override
            public void onStopTrackingTouch(SeekBar seekBar) { }
        });

        binding.btnSave.setOnClickListener(v -> saveVisit());
    }

    // Formatea la puntuación como "3 ★★★☆☆"
    private String formatRatingText(int rating) {
        StringBuilder stars = new StringBuilder();
        for (int i = 0; i < rating; i++) stars.append('★');
        for (int i = rating; i < 5; i++) stars.append('☆');
        return rating + " " + stars;
    }

    // Producto: cache simple en SharedPreferences para geocoding
    private static final String PREFS_GEOCODE = "geocode_cache";

    private void showDatePicker() {
        new DatePickerDialog(this, (view, year, month, dayOfMonth) -> {
            selectedCalendar.set(Calendar.YEAR, year);
            selectedCalendar.set(Calendar.MONTH, month);
            selectedCalendar.set(Calendar.DAY_OF_MONTH, dayOfMonth);
            binding.etDate.setText(dateFormat.format(selectedCalendar.getTime()));
        }, selectedCalendar.get(Calendar.YEAR), selectedCalendar.get(Calendar.MONTH), selectedCalendar.get(Calendar.DAY_OF_MONTH)).show();
    }

    private void showTimePicker() {
        new TimePickerDialog(this, (view, hourOfDay, minute) -> {
            selectedCalendar.set(Calendar.HOUR_OF_DAY, hourOfDay);
            selectedCalendar.set(Calendar.MINUTE, minute);
            binding.etTime.setText(timeFormat.format(selectedCalendar.getTime()));
        }, selectedCalendar.get(Calendar.HOUR_OF_DAY), selectedCalendar.get(Calendar.MINUTE), true).show();
    }

    private void saveVisit() {
        String city = binding.etCity.getText().toString().trim();
        String country = binding.etCountry.getText().toString().trim();
        String extra = binding.etExtra.getText().toString().trim();
        String latStr = binding.etLatitude.getText().toString().trim();
        String lonStr = binding.etLongitude.getText().toString().trim();
        String comment = binding.etComment.getText().toString().trim();
        float rating = binding.seekRating.getProgress();

        if (TextUtils.isEmpty(city) || TextUtils.isEmpty(country)) {
            Toast.makeText(this, getString(R.string.error_city_country_required), Toast.LENGTH_SHORT).show();
            return;
        }

        String uid = firebaseApi.getUid();
        if (uid == null) {
            Toast.makeText(this, getString(R.string.error_user_not_authenticated), Toast.LENGTH_SHORT).show();
            return;
        }

        Double lat = null, lon = null;
        try {
            if (!latStr.isEmpty()) lat = Double.parseDouble(latStr);
            if (!lonStr.isEmpty()) lon = Double.parseDouble(lonStr);
        } catch (NumberFormatException e) {
            Toast.makeText(this, getString(R.string.error_coords_invalid), Toast.LENGTH_SHORT).show();
            return;
        }

        Visit baseVisit = new Visit(city, country, uid);
        baseVisit.setExtraInfo(extra);
        baseVisit.setRating(rating);
        baseVisit.setComment(comment);
        baseVisit.setTimestamp(selectedCalendar.getTime());

        // Si lat/lon provistos por el usuario, usamos esos; si no, intentamos geocodificar con Nominatim (gratuito)
        if (lat != null && lon != null) {
            baseVisit.setLatitude(lat);
            baseVisit.setLongitude(lon);
            doSaveVisit(baseVisit);
        } else {
            // Deshabilitar botón para evitar clicks múltiples
            binding.btnSave.setEnabled(false);
            Toast.makeText(this, getString(R.string.msg_obtaining_coordinates), Toast.LENGTH_SHORT).show();

            openMapApi.geocode(city, country, new OpenMapAPI.GeocodeCallback() {
                @Override
                public void onSuccess(double lat, double lon) {
                    baseVisit.setLatitude(lat);
                    baseVisit.setLongitude(lon);
                    runOnUiThread(() -> {
                        binding.btnSave.setText(getString(R.string.action_saving));
                        doSaveVisit(baseVisit);
                    });
                }

                @Override
                public void onError(String message) {
                    runOnUiThread(() -> {
                        binding.btnSave.setText(getString(R.string.action_saving));
                        doSaveVisit(baseVisit);
                    });
                }
            });
        }
    }

    // Guarda el objeto Visit en Firestore (helper)
    private void doSaveVisit(Visit visit) {
        Task<DocumentReference> task = firebaseApi.addVisit(visit);
        if (task == null) {
            Toast.makeText(this, getString(R.string.error_user_not_authenticated), Toast.LENGTH_SHORT).show();
            binding.btnSave.setEnabled(true);
            binding.btnSave.setText(getString(R.string.action_save));
            return;
        }

        task.addOnSuccessListener(docRef -> {
                    Toast.makeText(this, getString(R.string.msg_visit_saved), Toast.LENGTH_SHORT).show();
                    binding.btnSave.setText(getString(R.string.action_saved));
                    // Pequeño retraso visual antes de cerrar
                    binding.btnSave.postDelayed(this::finish, 400);
                })
                .addOnFailureListener(e -> {
                    Toast.makeText(this, getString(R.string.error_saving_visit), Toast.LENGTH_SHORT).show();
                    binding.btnSave.setEnabled(true);
                    binding.btnSave.setText(getString(R.string.action_save));
                });
    }
}
