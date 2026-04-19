package com.david.worldapp.api;

import android.content.Context;
import android.content.SharedPreferences;
import android.util.Log;

import com.david.worldapp.BuildConfig;

import org.json.JSONArray;
import org.json.JSONObject;

import java.io.BufferedReader;
import java.io.InputStream;
import java.io.InputStreamReader;
import java.net.HttpURLConnection;
import java.net.URL;
import java.net.URLEncoder;

public class OpenMapAPI {

    private static final String TAG = "OpenMapAPI";
    private static final String PREFS_GEOCODE = "geocode_cache";
    private static OpenMapAPI instance;
    private final Context context;

    private OpenMapAPI(Context context) {
        this.context = context.getApplicationContext();
    }

    public static synchronized OpenMapAPI getInstance(Context context) {
        if (instance == null) {
            instance = new OpenMapAPI(context);
        }
        return instance;
    }

    public interface GeocodeCallback {
        void onSuccess(double lat, double lon);
        void onError(String message);
    }

    public interface ReverseGeocodeCallback {
        void onSuccess(String city, String country);
        void onError(String message);
    }

    public void geocode(String city, String country, GeocodeCallback callback) {
        String key = "geo|" + (city + "|" + country).toLowerCase().trim();
        
        // 1. Try Cache
        SharedPreferences prefs = context.getSharedPreferences(PREFS_GEOCODE, Context.MODE_PRIVATE);
        String cached = prefs.getString(key, null);
        if (cached != null) {
            String[] parts = cached.split("\\|");
            if (parts.length == 2) {
                try {
                    double lat = Double.parseDouble(parts[0]);
                    double lon = Double.parseDouble(parts[1]);
                    callback.onSuccess(lat, lon);
                    return;
                } catch (NumberFormatException ignored) {}
            }
        }

        // 2. Network call
        new Thread(() -> {
            try {
                String q = URLEncoder.encode(city + ", " + country, "UTF-8");
                String emailContact = BuildConfig.NOMINATIM_EMAIL;
                String urlStr = "https://nominatim.openstreetmap.org/search?q=" + q + 
                                "&format=json&limit=1&addressdetails=0&email=" + URLEncoder.encode(emailContact, "UTF-8");
                
                URL url = new URL(urlStr);
                HttpURLConnection conn = (HttpURLConnection) url.openConnection();
                conn.setRequestMethod("GET");
                conn.setRequestProperty("User-Agent", "WorldApp/1.0 (" + emailContact + ")");
                conn.setConnectTimeout(10000);
                conn.setReadTimeout(10000);

                int responseCode = conn.getResponseCode();
                if (responseCode == 200) {
                    InputStream is = conn.getInputStream();
                    BufferedReader br = new BufferedReader(new InputStreamReader(is));
                    StringBuilder sb = new StringBuilder();
                    String line;
                    while ((line = br.readLine()) != null) sb.append(line);
                    br.close();

                    JSONArray arr = new JSONArray(sb.toString());
                    if (arr.length() > 0) {
                        JSONObject obj = arr.getJSONObject(0);
                        double lat = obj.optDouble("lat", Double.NaN);
                        double lon = obj.optDouble("lon", Double.NaN);

                        if (!Double.isNaN(lat) && !Double.isNaN(lon)) {
                            // Save to Cache
                            prefs.edit().putString(key, lat + "|" + lon).apply();
                            callback.onSuccess(lat, lon);
                            return;
                        }
                    }
                    callback.onError("No results found");
                } else {
                    callback.onError("Server error: " + responseCode);
                }
            } catch (Exception e) {
                Log.e(TAG, "Geocoding error", e);
                callback.onError(e.getMessage());
            }
        }).start();
    }

    public void reverseGeocode(double lat, double lon, ReverseGeocodeCallback callback) {
        String key = String.format(java.util.Locale.US, "rev|%.5f|%.5f", lat, lon);
        SharedPreferences prefs = context.getSharedPreferences(PREFS_GEOCODE, Context.MODE_PRIVATE);
        String cached = prefs.getString(key, null);
        if (cached != null) {
            String[] parts = cached.split("\\|");
            if (parts.length == 2) {
                callback.onSuccess(parts[0], parts[1]);
                return;
            }
        }

        new Thread(() -> {
            try {
                String emailContact = BuildConfig.NOMINATIM_EMAIL;
                String urlStr = String.format(java.util.Locale.US,
                        "https://nominatim.openstreetmap.org/reverse?format=jsonv2&lat=%f&lon=%f&accept-language=%s&email=%s",
                        lat, lon, java.util.Locale.getDefault().getLanguage(), URLEncoder.encode(emailContact, "UTF-8"));
                
                URL url = new URL(urlStr);
                HttpURLConnection conn = (HttpURLConnection) url.openConnection();
                conn.setRequestMethod("GET");
                conn.setRequestProperty("User-Agent", "WorldApp/1.0 (" + emailContact + ")");
                conn.setConnectTimeout(10000);
                conn.setReadTimeout(10000);

                int responseCode = conn.getResponseCode();
                if (responseCode == 200) {
                    InputStream is = conn.getInputStream();
                    BufferedReader br = new BufferedReader(new InputStreamReader(is));
                    StringBuilder sb = new StringBuilder();
                    String line;
                    while ((line = br.readLine()) != null) sb.append(line);
                    br.close();

                    JSONObject obj = new JSONObject(sb.toString());
                    JSONObject address = obj.optJSONObject("address");
                    String city = null;
                    String country = null;

                    if (address != null) {
                        city = firstNonEmpty(address, "city", "town", "village", "hamlet", "municipality", "locality", "suburb", "county", "city_district", "borough", "neighbourhood", "state", "region");
                        country = address.optString("country", null);
                    }

                    if (city != null) {
                        prefs.edit().putString(key, city + "|" + country).apply();
                        callback.onSuccess(city, country);
                    } else {
                        callback.onError("Location details not found");
                    }
                } else {
                    callback.onError("Server error: " + responseCode);
                }
            } catch (Exception e) {
                Log.e(TAG, "Reverse geocoding error", e);
                callback.onError(e.getMessage());
            }
        }).start();
    }

    private String firstNonEmpty(JSONObject obj, String... keys) {
        for (String k : keys) {
            String v = obj.optString(k, "");
            if (!v.isEmpty()) return v;
        }
        return null;
    }
}
