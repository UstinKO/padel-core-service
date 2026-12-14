package com.padle.core.web.clubs;

public record ClubPage(Long id, String nombre, String direccion, String zonaCiudad, String telefonoContacto,
                       String emailContacto, String descripcion, String websiteUrl, String mapaUrl) {
    public String getDireccionCompleta() {
        if (direccion == null) {
            return zonaCiudad;
        }
        if (zonaCiudad == null) {
            return direccion;
        }
        return direccion + ", " + zonaCiudad;
    }
}
