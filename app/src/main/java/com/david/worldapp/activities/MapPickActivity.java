package com.david.worldapp.activities;

import android.Manifest;
import android.content.Intent;
import android.content.pm.PackageManager;
import android.os.Bundle;
import android.webkit.WebSettings;
import android.webkit.WebView;
import android.webkit.WebViewClient;
import android.widget.Toast;

import androidx.annotation.NonNull;
import androidx.appcompat.app.AlertDialog;
import androidx.appcompat.app.AppCompatActivity;
import androidx.core.app.ActivityCompat;
import androidx.core.content.ContextCompat;

import com.david.worldapp.R;
import com.david.worldapp.api.OpenMapAPI;
import com.david.worldapp.databinding.ActivityMapPickBinding;
import com.google.android.gms.location.FusedLocationProviderClient;
import com.google.android.gms.location.LocationServices;
import com.google.android.gms.location.Priority;

public class MapPickActivity extends AppCompatActivity {

    private ActivityMapPickBinding binding;
    private AlertDialog loadingDialog;
    private OpenMapAPI openMapApi;
    private FusedLocationProviderClient fusedLocationClient;

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        binding = ActivityMapPickBinding.inflate(getLayoutInflater());
        setContentView(binding.getRoot());

        fusedLocationClient = LocationServices.getFusedLocationProviderClient(this);
        openMapApi = OpenMapAPI.getInstance(this);

        WebSettings ws = binding.mapWebViewPick.getSettings();
        ws.setJavaScriptEnabled(true);
        ws.setDomStorageEnabled(true);

        binding.mapWebViewPick.setWebViewClient(new WebViewClient() {
            @Override
            public void onPageFinished(WebView view, String url) {
                super.onPageFinished(view, url);
                showLoading(false);
            }
        });

        binding.mapWebViewPick.addJavascriptInterface(new Object() {
            @android.webkit.JavascriptInterface
            @SuppressWarnings("unused")
            public void onLocationPicked(final double lat, final double lon) {
                runOnUiThread(() -> {
                    String msg = String.format(java.util.Locale.getDefault(), "Lat: %.6f\nLon: %.6f\n\n¿Confirmar esta ubicación?", lat, lon);
                    new AlertDialog.Builder(MapPickActivity.this)
                            .setTitle(getString(R.string.map_pick_confirm_title))
                            .setMessage(msg)
                            .setPositiveButton(android.R.string.ok, (d, w) -> {
                                Toast.makeText(MapPickActivity.this, getString(R.string.map_pick_rev_geocoding), Toast.LENGTH_SHORT).show();
                                showLoading(true);
                                openMapApi.reverseGeocode(lat, lon, new OpenMapAPI.ReverseGeocodeCallback() {
                                    @Override
                                    public void onSuccess(String city, String country) {
                                        runOnUiThread(() -> {
                                            showLoading(false);
                                            String info = city + ", " + country;
                                            Toast.makeText(MapPickActivity.this, getString(R.string.map_pick_locality_found) + ": " + info, Toast.LENGTH_SHORT).show();
                                            finishWithResult(lat, lon, city, country);
                                        });
                                    }

                                    @Override
                                    public void onError(String error) {
                                        runOnUiThread(() -> {
                                            showLoading(false);
                                            Toast.makeText(MapPickActivity.this, getString(R.string.map_pick_no_locality), Toast.LENGTH_SHORT).show();
                                            finishWithResult(lat, lon, null, null);
                                        });
                                    }
                                });
                            })
                            .setNegativeButton(android.R.string.cancel, (d, w) -> {
                                binding.mapWebViewPick.post(() -> binding.mapWebViewPick.evaluateJavascript("(function(){ if(window._selectionMarker){ map.removeLayer(window._selectionMarker); window._selectionMarker = null; } })();", null));
                            })
                            .setCancelable(true)
                            .show();
                });
            }
        }, "AndroidBridge");

        checkLocationPermissionAndStart();
    }

    @Override
    public void onRequestPermissionsResult(int requestCode, @NonNull String[] permissions, @NonNull int[] grantResults) {
        super.onRequestPermissionsResult(requestCode, permissions, grantResults);
        if (requestCode == 1001) {
            startLocationAndLoadMap();
        }
    }

    private void checkLocationPermissionAndStart() {
        if (ContextCompat.checkSelfPermission(this, Manifest.permission.ACCESS_FINE_LOCATION) != PackageManager.PERMISSION_GRANTED) {
            ActivityCompat.requestPermissions(this, new String[]{Manifest.permission.ACCESS_FINE_LOCATION}, 1001);
        } else {
            startLocationAndLoadMap();
        }
    }

    private void startLocationAndLoadMap() {
        showLoading(true);
        if (ContextCompat.checkSelfPermission(this, Manifest.permission.ACCESS_FINE_LOCATION) != PackageManager.PERMISSION_GRANTED) {
            loadMapAtLocation(20, 0, 2);
            return;
        }

        // Intentar obtener la última ubicación conocida
        fusedLocationClient.getLastLocation().addOnSuccessListener(this, location -> {
            if (location != null) {
                loadMapAtLocation(location.getLatitude(), location.getLongitude(), 15);
            } else {
                // Si la última es null, solicitar la ubicación actual (más lento pero seguro)
                fusedLocationClient.getCurrentLocation(Priority.PRIORITY_HIGH_ACCURACY, null)
                        .addOnSuccessListener(this, currLoc -> {
                            if (currLoc != null) {
                                loadMapAtLocation(currLoc.getLatitude(), currLoc.getLongitude(), 15);
                            } else {
                                loadMapAtLocation(20, 0, 2);
                            }
                        })
                        .addOnFailureListener(this, e -> loadMapAtLocation(20, 0, 2));
            }
        }).addOnFailureListener(this, e -> loadMapAtLocation(20, 0, 2));
    }

    private void loadMapAtLocation(double lat, double lon, int zoom) {
        String html = "<!DOCTYPE html>\n" +
                "<html><head><meta name=\"viewport\" content=\"width=device-width,initial-scale=1\"/>" +
                "<link rel=\"stylesheet\" href=\"https://unpkg.com/leaflet@1.9.4/dist/leaflet.css\"/>" +
                "<style>html,body,#map{height:100%;margin:0;padding:0;} .leaflet-bottom.leaflet-right{ bottom:24px !important; }</style></head><body>" +
                "<div id=\"map\"></div>" +
                "<script src=\"https://unpkg.com/leaflet@1.9.4/dist/leaflet.js\"></script>" +
                "<script>var map=L.map('map',{zoomControl:false}).setView([" + lat + ", " + lon + "], " + zoom + ");L.tileLayer('https://{s}.tile.openstreetmap.org/{z}/{x}/{y}.png',{maxZoom:19}).addTo(map);window._selectionMarker=null;" +
                "map.zoomControl = L.control.zoom({position:'bottomright'}).addTo(map);" +
                "map.on('click', function(e){ if(window._selectionMarker) map.removeLayer(window._selectionMarker); window._selectionMarker = L.marker(e.latlng).addTo(map); if(window.AndroidBridge && window.AndroidBridge.onLocationPicked){ window.AndroidBridge.onLocationPicked(e.latlng.lat, e.latlng.lng); } });" +
                "</script></body></html>";

        runOnUiThread(() -> {
            binding.mapWebViewPick.loadDataWithBaseURL(null, html, "text/html", "utf-8", null);
        });
    }

    private void finishWithResult(double lat, double lon, String city, String country) {
        Intent data = new Intent();
        data.putExtra("selected_lat", lat);
        data.putExtra("selected_lon", lon);
        if (city != null) data.putExtra("selected_city", city);
        if (country != null) data.putExtra("selected_country", country);
        setResult(RESULT_OK, data);
        finish();
    }

    private int dpToPx() {
        float density = getResources().getDisplayMetrics().density;
        return Math.round(24 * density);
    }

    @Override
    protected void onResume() {
        super.onResume();
        binding.mapWebViewPick.onResume();
    }

    @Override
    protected void onPause() {
        binding.mapWebViewPick.onPause();
        super.onPause();
    }

    @Override
    protected void onDestroy() {
        binding.mapWebViewPick.loadUrl("about:blank");
        binding.mapWebViewPick.stopLoading();
        super.onDestroy();
    }

    private void showLoading(boolean show) {
        if (show) {
            if (loadingDialog == null) {
                android.widget.FrameLayout container = new android.widget.FrameLayout(this);
                android.widget.ProgressBar progressBar = new android.widget.ProgressBar(this);
                android.widget.FrameLayout.LayoutParams lp = new android.widget.FrameLayout.LayoutParams(
                        android.widget.FrameLayout.LayoutParams.WRAP_CONTENT,
                        android.widget.FrameLayout.LayoutParams.WRAP_CONTENT);
                lp.gravity = android.view.Gravity.CENTER;
                int padding = dpToPx();
                container.setPadding(padding, padding, padding, padding);
                progressBar.setLayoutParams(lp);
                container.addView(progressBar);

                loadingDialog = new AlertDialog.Builder(this)
                        .setView(container)
                        .setCancelable(false)
                        .create();
                if (loadingDialog.getWindow() != null) {
                    loadingDialog.getWindow().setBackgroundDrawable(new android.graphics.drawable.ColorDrawable(android.graphics.Color.TRANSPARENT));
                }
            }
            loadingDialog.show();
        } else {
            if (loadingDialog != null && loadingDialog.isShowing()) loadingDialog.dismiss();
        }
    }
}