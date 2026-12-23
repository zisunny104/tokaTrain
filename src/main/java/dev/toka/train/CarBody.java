package dev.toka.train;

/** Geometry and block footprint must match the resource pack's variant order. */
enum CarBody {
    STANDARD("standard", 13, 8, 0),
    LONG("long", 15, 10, 14),
    /** As long as the standard one, with one-block side doors for a crew. */
    SERVICE("service", 13, 8, 0);

    final String id;
    final int length, bogieDistance, variantOffset;

    CarBody(String id, int length, int bogieDistance, int variantOffset) {
        this.id = id;
        this.length = length;
        this.bogieDistance = bogieDistance;
        this.variantOffset = variantOffset;
    }

    static CarBody parse(String id) {
        for (CarBody body : values()) if (body.id.equals(id)) return body;
        throw new IllegalArgumentException("Unknown body: " + id);
    }

    boolean door(int along) {
        int fromEnd = Math.min(along, length - 1 - along);
        return fromEnd == 3 || fromEnd == 4 && this != SERVICE;
    }
}
