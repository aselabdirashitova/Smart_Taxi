package kg.smarttaxi.common.admin;

import java.util.List;

public record AdminTariffOptions(
        List<String> vehicleClasses,
        List<String> dispatchModes,
        List<String> currencies
) { }
