package com.david.worldapp.models;

import com.google.firebase.firestore.DocumentId;
import com.google.firebase.firestore.ServerTimestamp;

import java.util.Date;

/**
 * Modelo de datos para una visita a una ciudad/pueblo.
 * Se almacena en Firestore en: users/{uid}/visits/{visitId}
 * Campos guardados: fecha (timestamp del servidor), ciudad, país, puntuación, comentario, uid.
 */
public class Visit {

    @DocumentId
    private String id;

    private String city;            // Nombre de la ciudad o pueblo (ej: "Barcelona")
    private String country;         // País o información que asegure la localización (ej: "España")
    private String extraInfo;       // Información opcional para desambiguar (ej: provincia, código)

    private Date timestamp;         // Fecha y hora de la visita

    private float rating;           // Puntuación 0-5 (0 = sin puntuar)
    private String comment;         // Comentario personal del usuario

    private Double latitude;        // Coordenadas opcionales
    private Double longitude;

    private String uid;             // UID del usuario propietario

    // Constructor vacío requerido por Firestore
    public Visit() {}

    /**
     * Constructor básico para crear una visita a una ciudad.
     * timestamp se asigna en el servidor cuando se guarda el documento.
     */
    public Visit(String city, String country, String uid) {
        this.city = city;
        this.country = country;
        this.uid = uid;
        this.extraInfo = "";
        this.rating = 0f;
        this.comment = "";
        this.timestamp = new java.util.Date(); // Fecha local inicial para que sea visible en consultas inmediatas
    }

    /**
     * Constructor con coordenadas opcionales.
     */
    public Visit(String city, String country, String uid, Double latitude, Double longitude) {
        this.city = city;
        this.country = country;
        this.uid = uid;
        this.extraInfo = "";
        this.rating = 0f;
        this.comment = "";
        this.latitude = latitude;
        this.longitude = longitude;
        this.timestamp = new java.util.Date(); // Fecha local inicial
    }

    // Getters y Setters

    public String getId() { return id; }
    public void setId(String id) { this.id = id; }

    public String getCity() { return city; }
    public void setCity(String city) { this.city = city; }

    public String getCountry() { return country; }
    public void setCountry(String country) { this.country = country; }

    public String getExtraInfo() { return extraInfo; }
    public void setExtraInfo(String extraInfo) { this.extraInfo = extraInfo; }

    public Date getTimestamp() { return timestamp; }
    public void setTimestamp(Date timestamp) { this.timestamp = timestamp; }

    public float getRating() { return rating; }
    public void setRating(float rating) { this.rating = rating; }

    public String getComment() { return comment; }
    public void setComment(String comment) { this.comment = comment; }

    public String getUid() { return uid; }
    public void setUid(String uid) { this.uid = uid; }

    public Double getLatitude() { return latitude; }
    public void setLatitude(Double latitude) { this.latitude = latitude; }

    public Double getLongitude() { return longitude; }
    public void setLongitude(Double longitude) { this.longitude = longitude; }
}
