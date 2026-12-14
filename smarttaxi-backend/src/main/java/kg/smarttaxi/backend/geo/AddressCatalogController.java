package kg.smarttaxi.backend.geo;

import kg.smarttaxi.common.geo.AddressCatalogEntry;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import java.util.List;

@RestController
@RequestMapping("/api/geocoding/addresses")
public class AddressCatalogController {
    private final AddressCatalogService catalog;

    public AddressCatalogController(AddressCatalogService catalog) {
        this.catalog = catalog;
    }

    @GetMapping
    public List<AddressCatalogEntry> search(@RequestParam String q) {
        return catalog.search(q);
    }

    @GetMapping("/{id}")
    public AddressCatalogEntry get(@PathVariable long id) {
        return catalog.get(id);
    }
}
