package kg.smarttaxi.common.geo;

/** A selectable OSM address item with its stable source identity and coordinates. */
public record AddressCatalogEntry(
        long id,
        String osmType,
        long osmId,
        String displayName,
        String street,
        String houseNumber,
        String locality,
        String objectName,
        double latitude,
        double longitude,
        String attribution
) { }
