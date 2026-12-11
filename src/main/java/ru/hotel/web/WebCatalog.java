package ru.hotel.web;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.function.Function;
import java.util.stream.Collectors;
import org.springframework.stereotype.Service;
import ru.hotel.catalog.AuraCatalog;
import ru.hotel.catalog.CatalogService;

@Service
class WebCatalog {
    private final CatalogService catalog;
    private final AuraCatalog aura;

    WebCatalog(CatalogService catalog, AuraCatalog aura) {
        this.catalog = catalog;
        this.aura = aura;
    }

    record Filters(LocalDate checkIn, LocalDate checkOut, Integer guestCount, String type, Long amenity,
                   BigDecimal minPrice, BigDecimal maxPrice, String search, Boolean onlyAvailable) {
        Filters complete(LocalDate today) {
            var start = checkIn == null ? today : checkIn;
            return new Filters(start, checkOut == null ? start.plusDays(1) : checkOut,
                    guestCount == null ? 1 : guestCount, type, amenity, minPrice, maxPrice, search, onlyAvailable);
        }
    }

    record Card(CatalogService.RoomType type, long stock, List<AuraCatalog.Room> available,
                List<CatalogService.Amenity> amenities, String image) {
        public int count() {
            return available.size();
        }
    }

    List<Card> cards(Filters filters) {
        validate(filters);
        var rooms = catalog.rooms();
        var available = aura.available(new CatalogService.Search(filters.checkIn(), filters.checkOut(),
                filters.guestCount()), false, filters.type(), filters.maxPrice()).stream()
                .collect(Collectors.groupingBy(AuraCatalog.Room::typeCode));
        Map<Long, CatalogService.Amenity> amenities = catalog.amenities().stream()
                .collect(Collectors.toMap(CatalogService.Amenity::id, Function.identity()));
        return catalog.types().stream()
                .filter(type -> filters.type() == null || filters.type().isBlank()
                        || type.code().equalsIgnoreCase(filters.type()))
                .filter(type -> filters.amenity() == null || type.amenityIds().contains(filters.amenity()))
                .filter(type -> filters.search() == null || filters.search().isBlank()
                        || (type.name() + " " + type.code()).toLowerCase(Locale.ROOT)
                                .contains(filters.search().strip().toLowerCase(Locale.ROOT)))
                .filter(type -> filters.minPrice() == null || type.basePrice().compareTo(filters.minPrice()) >= 0)
                .filter(type -> filters.maxPrice() == null || type.basePrice().compareTo(filters.maxPrice()) <= 0)
                .filter(type -> type.capacity() >= filters.guestCount())
                .map(type -> new Card(type, rooms.stream().filter(room -> room.roomTypeId() == type.id()).count(),
                        available.getOrDefault(type.code(), List.of()),
                        type.amenityIds().stream().map(amenities::get).toList(), image(type.code())))
                .filter(card -> card.stock() > 0 && (!Boolean.TRUE.equals(filters.onlyAvailable()) || card.count() > 0))
                .toList();
    }

    private static String image(String code) {
        return switch (code) {
            case "SUITE" -> "aura-suite.jpg";
            default -> "aura-room.jpg";
        };
    }

    private static void validate(Filters f) {
        if (f.guestCount() < 1 || f.guestCount() > 32767 || f.search() != null && f.search().length() > 120
                || f.minPrice() != null && f.minPrice().signum() < 0
                || f.maxPrice() != null && f.maxPrice().signum() < 0
                || f.minPrice() != null && f.maxPrice() != null && f.minPrice().compareTo(f.maxPrice()) > 0) {
            throw HotelException.invalid("Проверьте число гостей, строку поиска и диапазон цен.");
        }
    }
}
