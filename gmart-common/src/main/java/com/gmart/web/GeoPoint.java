package com.gmart.web;

/** Latitude/longitude in degrees (WGS84), as used by maps and phone GPS. */
public final class GeoPoint {

    private GeoPoint() {
    }

    /** Both null (no pin) or a valid pair; anything else is a customer-facing error. */
    public static void validate(Double lat, Double lng) {
        if (lat == null && lng == null) return;
        if (lat == null || lng == null || lat < -90 || lat > 90 || lng < -180 || lng > 180 || lat.isNaN() || lng.isNaN()) {
            throw new BusinessException("That map location isn't valid");
        }
    }

    /** Distance in kilometres (haversine). */
    public static double km(double lat1, double lng1, double lat2, double lng2) {
        double dLat = Math.toRadians(lat2 - lat1), dLng = Math.toRadians(lng2 - lng1);
        double a = Math.sin(dLat / 2) * Math.sin(dLat / 2)
                + Math.cos(Math.toRadians(lat1)) * Math.cos(Math.toRadians(lat2)) * Math.sin(dLng / 2) * Math.sin(dLng / 2);
        return 6371.0 * 2 * Math.atan2(Math.sqrt(a), Math.sqrt(1 - a));
    }
}
