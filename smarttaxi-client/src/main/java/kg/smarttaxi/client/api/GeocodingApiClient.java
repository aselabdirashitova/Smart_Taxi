package kg.smarttaxi.client.api;

import kg.smarttaxi.common.geo.GeocodedAddress;
import kg.smarttaxi.common.geo.AddressCatalogEntry;

import java.net.URLEncoder;
import java.nio.charset.StandardCharsets;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.util.concurrent.CompletableFuture;
import java.util.List;

public class GeocodingApiClient {
    public CompletableFuture<List<AddressCatalogEntry>> searchCatalog(String query) {
        String encoded = URLEncoder.encode(query, StandardCharsets.UTF_8);
        HttpRequest request = ApiSupport.authorizedRequest(
                ApiSupport.BASE_URL + "/api/geocoding/addresses?q=" + encoded).GET().build();
        return ApiSupport.HTTP.sendAsync(request, HttpResponse.BodyHandlers.ofString())
                .thenApply(response -> {
                    if (response.statusCode() < 200 || response.statusCode() >= 300) {
                        throw new IllegalStateException(ApiSupport.errorMessage(response.statusCode(), response.body()));
                    }
                    try {
                        return ApiSupport.JSON.readerForListOf(AddressCatalogEntry.class).readValue(response.body());
                    } catch (Exception e) {
                        throw new IllegalStateException("Не удалось прочитать адреса", e);
                    }
                });
    }

    public CompletableFuture<GeocodedAddress> reverse(double latitude, double longitude) {
        String path = ApiSupport.BASE_URL + "/api/geocoding/reverse?lat=" + latitude + "&lon=" + longitude;
        HttpRequest request = ApiSupport.authorizedRequest(path).GET().build();
        return ApiSupport.HTTP.sendAsync(request, HttpResponse.BodyHandlers.ofString())
                .thenApply(response -> {
                    if (response.statusCode() < 200 || response.statusCode() >= 300) {
                        throw new IllegalStateException(ApiSupport.errorMessage(response.statusCode(), response.body()));
                    }
                    try {
                        return ApiSupport.JSON.readValue(response.body(), GeocodedAddress.class);
                    } catch (Exception e) {
                        throw new IllegalStateException("Не удалось прочитать адрес", e);
                    }
                });
    }

    public CompletableFuture<GeocodedAddress> search(String query) {
        String encoded = URLEncoder.encode(query, StandardCharsets.UTF_8);
        HttpRequest request = ApiSupport.authorizedRequest(ApiSupport.BASE_URL + "/api/geocoding/search?q=" + encoded)
                .GET().build();
        return ApiSupport.HTTP.sendAsync(request, HttpResponse.BodyHandlers.ofString())
                .thenApply(response -> {
                    if (response.statusCode() < 200 || response.statusCode() >= 300) {
                        throw new IllegalStateException(ApiSupport.errorMessage(response.statusCode(), response.body()));
                    }
                    try {
                        return ApiSupport.JSON.readValue(response.body(), GeocodedAddress.class);
                    } catch (Exception e) {
                        throw new IllegalStateException("Не удалось прочитать адрес", e);
                    }
                });
    }
}
