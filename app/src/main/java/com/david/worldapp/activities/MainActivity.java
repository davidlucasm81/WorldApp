package com.david.worldapp.activities;

import android.Manifest;
import android.content.Intent;
import android.content.pm.PackageManager;
import android.annotation.SuppressLint;
import android.location.Location;
import android.os.Bundle;
import android.util.Log;
import android.view.View;
import android.webkit.WebSettings;
import android.webkit.WebView;
import android.webkit.WebViewClient;
import android.widget.PopupMenu;
import android.widget.Toast;

import androidx.annotation.NonNull;
import androidx.appcompat.app.AppCompatActivity;
import androidx.core.app.ActivityCompat;
import androidx.core.content.ContextCompat;

import com.bumptech.glide.Glide;
import com.bumptech.glide.load.resource.bitmap.CircleCrop;
import com.google.android.gms.location.FusedLocationProviderClient;
import com.google.android.gms.location.LocationServices;
import com.google.firebase.auth.FirebaseUser;
import com.google.firebase.firestore.ListenerRegistration;
import com.david.worldapp.R;
import com.david.worldapp.api.FirebaseAPI;
import com.david.worldapp.databinding.ActivityMainBinding;

import java.text.SimpleDateFormat;
import java.util.Calendar;
import java.util.HashSet;
import java.util.Locale;
import java.util.Set;
import java.util.TimeZone;

import com.google.android.material.datepicker.CalendarConstraints;
import com.google.android.material.datepicker.MaterialDatePicker;

public class MainActivity extends AppCompatActivity {

    private static final String TAG = "MainActivity";
    private static final int LOCATION_PERMISSION_REQUEST_CODE = 1001;

    private ActivityMainBinding binding;
    private WebView mapWebView;
    private FirebaseAPI firebaseApi;
    private FusedLocationProviderClient fusedLocationClient;
    private ListenerRegistration visitsListener;
    private boolean isMapReady = false;

    // Fecha seleccionada actualmente para el filtro
    private final Calendar selectedDate = Calendar.getInstance();
    private boolean isMapView = true;  // true = mapa, false = lista
    private boolean selectLocationMode = false;
    // Coordenadas seleccionadas en modo selección (pendientes de confirmar)
    private Double pendingSelectedLat = null;
    private Double pendingSelectedLon = null;
    private final Set<Long> availableDates = new HashSet<>();
    private boolean datesLoaded = false;

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        binding = ActivityMainBinding.inflate(getLayoutInflater());
        setContentView(binding.getRoot());
        // Detectar si hemos sido lanzados en modo selección de ubicación
        selectLocationMode = getIntent() != null && getIntent().getBooleanExtra("selectLocationMode", false);

        firebaseApi = FirebaseAPI.getInstance();

        // Seguridad: si por algún motivo llegamos aquí sin sesión, volvemos al login
        FirebaseUser currentUser = firebaseApi.getCurrentUser();
        if (currentUser == null) {
            navigateToLogin();
            return;
        }

        setupUI(currentUser);
        setupMap();
        setupListeners();
        loadAvailableDates();
    }

    @Override
    protected void onNewIntent(@NonNull Intent intent) {
        super.onNewIntent(intent);
        setIntent(intent);
        boolean newSelect = intent.getBooleanExtra("selectLocationMode", false);
        if (newSelect) {
            selectLocationMode = true;
            // Si el mapa ya está inicializado, activamos el modo de selección inmediatamente
            enableSelectionOnMap();
            // Indicamos al usuario qué tiene que hacer
            runOnUiThread(() -> com.google.android.material.snackbar.Snackbar.make(
                    binding.getRoot(), getString(R.string.map_pick_instruction), com.google.android.material.snackbar.Snackbar.LENGTH_LONG
            ).show());
        }
    }

    // Inyecta JS para activar modo selección si el WebView ya está listo
    private void enableSelectionOnMap() {
        if (mapWebView == null) return;
        final String js = "(function(){ if(window._selectionEnabled) return; map.on('click', function(e){ if(window._selectionMarker) map.removeLayer(window._selectionMarker); window._selectionMarker = L.marker(e.latlng).addTo(map); if(window.AndroidBridge && window.AndroidBridge.onLocationPicked){ window.AndroidBridge.onLocationPicked(e.latlng.lat, e.latlng.lng); } }); window._selectionEnabled = true; })();";
        mapWebView.post(() -> mapWebView.evaluateJavascript(js, null));
    }

    // ─────────────────────────────────────────────
    //  CONFIGURACIÓN DE UI
    // ─────────────────────────────────────────────

    /**
     * Configura los elementos de UI con los datos del usuario autenticado
     */
    private void setupUI(FirebaseUser user) {
        // Cargar foto de perfil del usuario
        if (user.getPhotoUrl() != null) {
            Glide.with(this)
                    .load(user.getPhotoUrl())
                    .transform(new CircleCrop())
                    .placeholder(R.drawable.ic_default_avatar)
                    .error(R.drawable.ic_default_avatar)
                    .into(binding.ivUserAvatar);
        }

        // Mostrar fecha de hoy en el chip
        updateDateChip(selectedDate);
    }

    /**
     * Actualiza el texto del chip de fecha
     */
    private void updateDateChip(Calendar calendar) {
        Calendar today = Calendar.getInstance();
        Calendar yesterday = Calendar.getInstance();
        yesterday.add(Calendar.DAY_OF_YEAR, -1);

        String label;
        if (isSameDay(calendar, today)) {
            label = getString(R.string.hoy);
        } else if (isSameDay(calendar, yesterday)) {
            label = getString(R.string.ayer);
        } else {
            SimpleDateFormat sdf = new SimpleDateFormat("d MMM yyyy", new Locale("es", "ES"));
            label = sdf.format(calendar.getTime());
        }

        binding.chipDateFilter.setText(label);
    }

    // ─────────────────────────────────────────────
    //  MAPA
    // ─────────────────────────────────────────────

    @SuppressLint("SetJavaScriptEnabled")
    private void setupMap() {
        // Configurar WebView para cargar un mapa Leaflet (OpenStreetMap)
        mapWebView = binding.mapWebView;
        WebSettings ws = mapWebView.getSettings();
        ws.setJavaScriptEnabled(true);
        ws.setDomStorageEnabled(true);
        mapWebView.setWebViewClient(new WebViewClient() {
            @Override
            public void onPageFinished(WebView view, String url) {
                super.onPageFinished(view, url);
                isMapReady = true;
                Log.d(TAG, "Mapa cargado y listo.");
                // Forzar recarga de visitas ahora que el JS está disponible
                loadVisitsOnMap(selectedDate);
            }
        });

        // Cargar HTML inline con Leaflet (tiles OSM). Ajustable según necesidades.
        // Este HTML define funciones JS para añadir marcadores, limpiar y dibujar la polilínea de ruta diaria.
        // Usamos Leaflet + Leaflet.markercluster (CDN gratuito) para clusterizar marcadores
        String html = "<!DOCTYPE html>\n" +
                "<html><head><meta name=\"viewport\" content=\"width=device-width, initial-scale=1.0\"/>" +
                "<link rel=\"stylesheet\" href=\"https://unpkg.com/leaflet@1.9.4/dist/leaflet.css\"/>" +
                "<link rel=\"stylesheet\" href=\"https://unpkg.com/leaflet.markercluster@1.5.3/dist/MarkerCluster.css\"/>" +
                "<link rel=\"stylesheet\" href=\"https://unpkg.com/leaflet.markercluster@1.5.3/dist/MarkerCluster.Default.css\"/>" +
                // Estilos para mejorar tamaño y visibilidad de los controles (+/-)
                "<style>html,body,#map{height:100%;margin:0;padding:0} " +
                ".leaflet-control-zoom a{width:44px;height:44px;line-height:44px;font-size:20px;} " +
                ".leaflet-control-zoom{box-shadow:0 2px 6px rgba(0,0,0,0.35);border-radius:8px;overflow:hidden;} " +
                ".leaflet-control-zoom a.leaflet-control-zoom-in, .leaflet-control-zoom a.leaflet-control-zoom-out{background:rgba(255,255,255,0.95);color:#111;} " +
                "</style></head><body>" +
                "<div id=\"map\"></div>" +
                "<script src=\"https://unpkg.com/leaflet@1.9.4/dist/leaflet.js\"></script>" +
                "<script src=\"https://unpkg.com/leaflet.markercluster@1.5.3/dist/leaflet.markercluster.js\"></script>" +
                "<script>var map = L.map('map').setView([20,0],2);" +
                "L.tileLayer('https://{s}.tile.openstreetmap.org/{z}/{x}/{y}.png', {maxZoom:19}).addTo(map);" +
                // Forzamos controles de zoom visibles y en esquina superior izquierda
                "map.zoomControl.setPosition('topright');" +
                "window._visitMarkers = []; window._visitPolyline = null; window._markerCluster = L.markerClusterGroup(); map.addLayer(window._markerCluster);" +
                "window.addMarker = function(lat,lng,title,id){ " +
                    "var m = L.marker([lat,lng]); m.bindPopup(title||''); " +
                    "m.on('click', function(){ if(window.AndroidBridge && window.AndroidBridge.onMarkerClick){ window.AndroidBridge.onMarkerClick(id||''); } }); " +
                    "window._markerCluster.addLayer(m); window._visitMarkers.push(m); " +
                "};" +
                "window.clearMarkers = function(){ " +
                    "if(window._visitPolyline){ map.removeLayer(window._visitPolyline); window._visitPolyline = null; } " +
                    "if(window._markerCluster){ window._markerCluster.clearLayers(); } window._visitMarkers = []; " +
                "};" +
                "window.drawRoute = function(coords){ " +
                    "if(window._visitPolyline){ map.removeLayer(window._visitPolyline); window._visitPolyline = null; } " +
                    "if(!coords || coords.length === 0) return; " +
                    "var latlngs = coords.map(function(c){ return [c.lat, c.lng]; }); " +
                    "window._visitPolyline = L.polyline(latlngs, {color:'#1976D2', weight:4, opacity:0.8}).addTo(map); " +
                    "try{ map.fitBounds(window._visitPolyline.getBounds(), {padding:[50,50]}); }catch(e){} " +
                "};" +
                "</script></body></html>";

                    mapWebView.loadDataWithBaseURL(null, html, "text/html", "utf-8", null);
                    // Añadir bridge para recibir clicks en marcadores y selección de ubicación
                    mapWebView.addJavascriptInterface(new Object() {
                        @android.webkit.JavascriptInterface
                        @SuppressWarnings("unused")
                        public void onMarkerClick(String visitId) {
                            if (visitId == null || visitId.isEmpty()) return;
                            runOnUiThread(() -> openVisitDetail(visitId));
                        }

                        // Llamada desde JS cuando el usuario hace click en el mapa en modo selección
                        @android.webkit.JavascriptInterface
                        @SuppressWarnings("unused")
                        public void onLocationPicked(final double lat, final double lon) {
                            if (!selectLocationMode) return;
                            // Guardamos temporalmente y pedimos confirmación al usuario
                            pendingSelectedLat = lat;
                            pendingSelectedLon = lon;
                            runOnUiThread(() -> new androidx.appcompat.app.AlertDialog.Builder(MainActivity.this)
                                        .setTitle("Confirmar ubicación")
                                        .setMessage("Lat: " + lat + "\nLon: " + lon + "\n\n¿Confirmar esta ubicación?")
                                        .setPositiveButton("OK", (dialog, which) -> {
                                            Intent data = new Intent();
                                            data.putExtra("selected_lat", pendingSelectedLat);
                                            data.putExtra("selected_lon", pendingSelectedLon);
                                            setResult(RESULT_OK, data);
                                            finish();
                                        })
                                        .setNegativeButton("Cancelar", (dialog, which) -> {
                                            // Eliminar marcador de selección en el mapa
                                            if (mapWebView != null) {
                                                mapWebView.post(() -> mapWebView.evaluateJavascript(
                                                        "(function(){ if(window._selectionMarker){ map.removeLayer(window._selectionMarker); window._selectionMarker = null; } })();",
                                                        null));
                                            }
                                        })
                                        .setCancelable(true)
                                        .show());
                        }
                    }, "AndroidBridge");

        // Inicializar cliente de localización
        fusedLocationClient = LocationServices.getFusedLocationProviderClient(this);

        // Intentamos centrar en la ubicación del dispositivo si hay permiso
        enableMyLocationIfPermitted();

            // Si estamos en modo selección, inyectamos un listener en el mapa que capture clicks y devuelva lat/lon
                    if (selectLocationMode) {
                        final String js = "(function(){ if(window._selectionEnabled) return; map.on('click', function(e){ if(window._selectionMarker) map.removeLayer(window._selectionMarker); window._selectionMarker = L.marker(e.latlng).addTo(map); if(window.AndroidBridge && window.AndroidBridge.onLocationPicked){ window.AndroidBridge.onLocationPicked(e.latlng.lat, e.latlng.lng); } }); window._selectionEnabled = true; })();";
                        mapWebView.post(() -> mapWebView.evaluateJavascript(js, null));
                    }

    }
        // No necesitamos aplicar offsets manuales: el layout coloca la tarjeta arriba y el WebView debajo.

    /**
     * Pide permiso de ubicación si no está concedido
     */
    @SuppressLint("MissingPermission") // comprobamos permisos antes de llamar a getLastLocation
    private void enableMyLocationIfPermitted() {
        if (!isMapReady) return;
        if (ContextCompat.checkSelfPermission(this, Manifest.permission.ACCESS_FINE_LOCATION)
                == PackageManager.PERMISSION_GRANTED) {
            // Obtenemos la última ubicación conocida y centramos el mapa mediante JS
            fusedLocationClient.getLastLocation().addOnSuccessListener(this, (Location location) -> {
                if (location != null && mapWebView != null) {
                    double lat = location.getLatitude();
                    double lon = location.getLongitude();
                    String js = String.format(java.util.Locale.US, "map.setView([%f,%f],14); window.addMarker(%f,%f,'%s');", lat, lon, lat, lon, escapeJs(getString(R.string.tu_ubicacion)));
                    mapWebView.post(() -> mapWebView.evaluateJavascript(js, null));
                }
            }).addOnFailureListener(e -> Log.w(TAG, "No se pudo obtener la ubicación", e));
        } else {
            ActivityCompat.requestPermissions(this,
                    new String[]{Manifest.permission.ACCESS_FINE_LOCATION},
                    LOCATION_PERMISSION_REQUEST_CODE);
        }
    }

    @Override
    public void onRequestPermissionsResult(int requestCode, @NonNull String[] permissions,
                                           @NonNull int[] grantResults) {
        super.onRequestPermissionsResult(requestCode, permissions, grantResults);
        if (requestCode == LOCATION_PERMISSION_REQUEST_CODE) {
            if (grantResults.length > 0 && grantResults[0] == PackageManager.PERMISSION_GRANTED) {
                enableMyLocationIfPermitted();
                // Después de permitir, recargar visitas por si queremos centrar en ubicación
                loadVisitsOnMap(selectedDate);
            }
        }
    }

    // ─────────────────────────────────────────────
    //  LISTENERS
    // ─────────────────────────────────────────────

    private void setupListeners() {

        // Chip de fecha → abre selector de fecha
        binding.chipDateFilter.setOnClickListener(v -> showDatePickerDialog());

        // Botón alternar vista mapa/lista
        binding.btnToggleView.setOnClickListener(v -> toggleView());

        // FAB añadir visita
        binding.fabAddVisit.setOnClickListener(v -> openAddVisitScreen());

        // Switch para mostrar/ocultar la ruta
        binding.switchShowRoute.setOnCheckedChangeListener((buttonView, isChecked) -> {
            // Recargar marcadores/ruta según el estado
            loadVisitsOnMap(selectedDate);
        });

        // Avatar del usuario → menú de opciones
        binding.ivUserAvatar.setOnClickListener(this::showUserMenu);
    }

    /**
     * Muestra el MaterialDatePicker para seleccionar fecha (solo días con visitas)
     */
    private void showDatePickerDialog() {
        if (availableDates.isEmpty()) {
            loadAvailableDates();
            Toast.makeText(this, "No hay visitas registradas o cargando...", Toast.LENGTH_SHORT).show();
            return;
        }

        CalendarConstraints.Builder constraintsBuilder = new CalendarConstraints.Builder();
        constraintsBuilder.setValidator(new VisitsDateValidator(availableDates));

        // Convertir la fecha seleccionada actual a UTC para el picker
        Calendar utcCal = Calendar.getInstance(TimeZone.getTimeZone("UTC"));
        utcCal.set(selectedDate.get(Calendar.YEAR), selectedDate.get(Calendar.MONTH), selectedDate.get(Calendar.DAY_OF_MONTH), 0, 0, 0);
        utcCal.set(Calendar.MILLISECOND, 0);
        long selection = utcCal.getTimeInMillis();

        MaterialDatePicker<Long> datePicker = MaterialDatePicker.Builder.datePicker()
                .setTitleText("Selecciona una fecha con visitas")
                .setSelection(selection)
                .setCalendarConstraints(constraintsBuilder.build())
                .build();

        datePicker.addOnPositiveButtonClickListener(selection1 -> {
            Calendar cal = Calendar.getInstance(TimeZone.getTimeZone("UTC"));
            cal.setTimeInMillis(selection1);
            selectedDate.set(cal.get(Calendar.YEAR), cal.get(Calendar.MONTH), cal.get(Calendar.DAY_OF_MONTH));
            updateDateChip(selectedDate);
            loadVisitsOnMap(selectedDate);
        });

        datePicker.show(getSupportFragmentManager(), "DATE_PICKER");
    }

    /**
     * Alterna entre vista mapa y vista lista
     */
    private void toggleView() {
        isMapView = !isMapView;
        if (isMapView) {
            binding.btnToggleView.setText(getString(R.string.lista));
            binding.btnToggleView.setIconResource(R.drawable.ic_list);
            // Mostrar mapa (el fragmento siempre está visible)
            binding.mapWebView.setVisibility(View.VISIBLE);  // placeholder
            Toast.makeText(this, getString(R.string.vista_mapa), Toast.LENGTH_SHORT).show();
        } else {
            binding.btnToggleView.setText(getString(R.string.mapa));
            binding.btnToggleView.setIconResource(R.drawable.ic_map);
            // TODO Fase 2: lanzar ListActivity o mostrar BottomSheet con lista
            Toast.makeText(this, getString(R.string.vista_lista_prox), Toast.LENGTH_SHORT).show();
        }
    }

    /**
     * Abre la pantalla de añadir visita (Fase 2)
     */
    private void openAddVisitScreen() {
        Intent intent = new Intent(this, AddVisitActivity.class);
        startActivity(intent);
    }

    /**
     * Menú popup en el avatar: ver perfil o cerrar sesión
     */
    private void showUserMenu(View anchor) {
        PopupMenu popup = new PopupMenu(this, anchor);
        popup.getMenuInflater().inflate(R.menu.menu_user, popup.getMenu());

        FirebaseUser user = firebaseApi.getCurrentUser();
        if (user != null) {
            popup.getMenu().findItem(R.id.menu_user_name)
                    .setTitle(user.getDisplayName())
                    .setEnabled(false);  // Solo informativo
        }

        popup.setOnMenuItemClickListener(item -> {
            int id = item.getItemId();
            if (id == R.id.menu_sign_out) {
                signOut();
                return true;
            }
            return false;
        });
        popup.show();
    }

    private void openVisitDetail(String visitId) {
        Intent intent = new Intent(this, VisitDetailActivity.class);
        intent.putExtra("visitId", visitId);
        startActivity(intent);
    }

    // ─────────────────────────────────────────────
    //  FIRESTORE — CARGA DE DATOS
    // ─────────────────────────────────────────────

    /**
     * Carga los marcadores del día seleccionado en el mapa y escucha cambios en tiempo real.
     * Estructura Firestore: users/{uid}/visits/{visitId}
     */
    private void loadVisitsOnMap(Calendar calendar) {
        if (mapWebView == null || !isMapReady) return;

        // Cancelar el listener anterior si existe (por cambio de fecha o recreación)
        if (visitsListener != null) {
            visitsListener.remove();
        }

        FirebaseUser user = firebaseApi.getCurrentUser();
        if (user == null) return;

        com.google.firebase.firestore.Query query = firebaseApi.getVisitsForDateQuery(calendar);
        if (query == null) return;

        visitsListener = query.addSnapshotListener(this, (querySnapshot, e) -> {
                    if (e != null) {
                        Log.e(TAG, "Error escuchando visitas", e);
                        return;
                    }

                    if (querySnapshot != null) {
                        Log.d(TAG, "Visitas actualizadas: " + querySnapshot.size());

                        // Limpiar marcadores en el WebView
                        mapWebView.post(() -> mapWebView.evaluateJavascript("window.clearMarkers();", null));

                        // Construir lista de coordenadas en orden temporal
                        java.util.List<String> coordJsonItems = new java.util.ArrayList<>();
                        for (com.google.firebase.firestore.DocumentSnapshot doc : querySnapshot.getDocuments()) {
                            Double lat = doc.getDouble("latitude");
                            Double lon = doc.getDouble("longitude");
                            String name = doc.getString("placeName");
                            if (name == null) {
                                String city = doc.getString("city");
                                String country = doc.getString("country");
                                name = city != null ? (city + (country != null ? ", " + country : "")) : "";
                            }
                            if (lat != null && lon != null) {
                                String visitId = doc.getId();
                                String js = String.format(java.util.Locale.US, "window.addMarker(%f,%f,'%s','%s');", lat, lon, escapeJs(name), escapeJs(visitId));
                                mapWebView.post(() -> mapWebView.evaluateJavascript(js, null));
                                // Añadimos al array que formará la polilínea
                                coordJsonItems.add(String.format(java.util.Locale.US, "{\"lat\":%f,\"lng\":%f}", lat, lon));
                            }
                        }

                        // Llamar a drawRoute solo si el usuario tiene activada la opción
                        if (binding.switchShowRoute.isChecked()) {
                            String coordsArray = "[" + String.join(",", coordJsonItems) + "]";
                            String jsDraw = String.format("window.drawRoute(%s);", coordsArray);
                            mapWebView.post(() -> mapWebView.evaluateJavascript(jsDraw, null));
                        }

                        int count = querySnapshot.size();
                        String text = count == 1 ? getString(R.string.lugar_singular) : String.format(getString(R.string.lugares_plural), count);
                        binding.tvPlaceCount.setText(text);
                    }
                });
    }

    // ─────────────────────────────────────────────
    //  AUTH — CERRAR SESIÓN
    // ─────────────────────────────────────────────

    private void signOut() {
        // Cerrar sesión en Firebase
        firebaseApi.signOut();

        // Cerrar sesión en Credential Manager (reemplaza al antiguo One Tap signOut)
        androidx.credentials.CredentialManager credentialManager = androidx.credentials.CredentialManager.create(this);
        credentialManager.clearCredentialStateAsync(new androidx.credentials.ClearCredentialStateRequest(), null, Runnable::run, new androidx.credentials.CredentialManagerCallback<Void, androidx.credentials.exceptions.ClearCredentialException>() {
            @Override
            public void onResult(Void result) {
                Log.d(TAG, "Sesión de credenciales cerrada.");
                runOnUiThread(() -> navigateToLogin());
            }

            @Override
            public void onError(@NonNull androidx.credentials.exceptions.ClearCredentialException e) {
                Log.e(TAG, "Error al cerrar sesión de credenciales", e);
                runOnUiThread(() -> navigateToLogin());
            }
        });
    }

    private void loadAvailableDates() {
        // Intentar cargar desde SharedPreferences primero para rapidez
        if (availableDates.isEmpty()) {
            android.content.SharedPreferences prefs = getSharedPreferences("worldapp_cache", MODE_PRIVATE);
            Set<String> cachedDates = prefs.getStringSet("available_dates", null);
            if (cachedDates != null) {
                for (String d : cachedDates) {
                    availableDates.add(Long.parseLong(d));
                }
                Log.d(TAG, "Fechas cargadas desde caché local: " + availableDates.size());
            }
        }

        // Si ya hemos cargado de Firebase en esta sesión, no repetir
        if (datesLoaded) return;

        firebaseApi.getAllVisits().addOnSuccessListener(querySnapshot -> {
            if (querySnapshot != null) {
                availableDates.clear();
                Set<String> datesToCache = new HashSet<>();
                for (com.google.firebase.firestore.DocumentSnapshot doc : querySnapshot.getDocuments()) {
                    java.util.Date date = doc.getDate("timestamp");
                    if (date != null) {
                        Calendar cal = Calendar.getInstance(TimeZone.getTimeZone("UTC"));
                        cal.setTime(date);
                        cal.set(Calendar.HOUR_OF_DAY, 0);
                        cal.set(Calendar.MINUTE, 0);
                        cal.set(Calendar.SECOND, 0);
                        cal.set(Calendar.MILLISECOND, 0);
                        long time = cal.getTimeInMillis();
                        availableDates.add(time);
                        datesToCache.add(String.valueOf(time));
                    }
                }
                datesLoaded = true;
                Log.d(TAG, "Fechas con visitas cargadas de Firebase: " + availableDates.size());

                // Guardar en SharedPreferences para la próxima vez
                getSharedPreferences("worldapp_cache", MODE_PRIVATE)
                        .edit()
                        .putStringSet("available_dates", datesToCache)
                        .apply();
            }
        }).addOnFailureListener(e -> Log.e(TAG, "Error cargando fechas con visitas", e));
    }

    // Validador personalizado para el MaterialDatePicker
    private static class VisitsDateValidator implements CalendarConstraints.DateValidator {
        private final Set<Long> allowedDates;

        VisitsDateValidator(Set<Long> allowedDates) {
            this.allowedDates = allowedDates;
        }

        @Override
        public boolean isValid(long date) {
            return allowedDates.contains(date);
        }

        @Override
        public int describeContents() { return 0; }

        @Override
        public void writeToParcel(android.os.Parcel dest, int flags) {
            dest.writeSerializable(new HashSet<>(allowedDates));
        }

        public static final android.os.Parcelable.Creator<VisitsDateValidator> CREATOR =
                new android.os.Parcelable.Creator<VisitsDateValidator>() {
                    @Override
                    public VisitsDateValidator createFromParcel(android.os.Parcel in) {
                        @SuppressWarnings("unchecked")
                        Set<Long> dates = in.readSerializable(HashSet.class.getClassLoader(), HashSet.class);
                        return new VisitsDateValidator(dates);
                    }

                    @Override
                    public VisitsDateValidator[] newArray(int size) {
                        return new VisitsDateValidator[size];
                    }
                };
    }

    private void navigateToLogin() {
        Intent intent = new Intent(MainActivity.this, LoginActivity.class);
        intent.setFlags(Intent.FLAG_ACTIVITY_NEW_TASK | Intent.FLAG_ACTIVITY_CLEAR_TASK);
        startActivity(intent);
        overrideActivityTransition(OVERRIDE_TRANSITION_OPEN, android.R.anim.fade_in, android.R.anim.fade_out);
        finish();
    }

    // ─────────────────────────────────────────────
    //  UTILIDADES
    // ─────────────────────────────────────────────

    private boolean isSameDay(Calendar c1, Calendar c2) {
        return c1.get(Calendar.YEAR) == c2.get(Calendar.YEAR) &&
                c1.get(Calendar.DAY_OF_YEAR) == c2.get(Calendar.DAY_OF_YEAR);
    }

    // Escapa una cadena para usar en llamadas JS simples
    private static String escapeJs(String s) {
        if (s == null) return "";
        return s.replace("\\", "\\\\").replace("'", "\\'").replace("\n", "\\n");
    }

    @Override
    protected void onResume() {
        super.onResume();
        if (mapWebView != null) mapWebView.onResume();
        loadVisitsOnMap(selectedDate);
        loadAvailableDates();
    }

    @Override
    protected void onPause() {
        if (mapWebView != null) mapWebView.onPause();
        super.onPause();
    }

    @Override
    protected void onDestroy() {
        if (mapWebView != null) {
            mapWebView.loadUrl("about:blank");
            mapWebView.stopLoading();
        }
        super.onDestroy();
    }
    
}