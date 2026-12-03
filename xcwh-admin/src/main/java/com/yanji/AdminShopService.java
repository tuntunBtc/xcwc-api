package com.yanji;

import static com.yanji.ShopCatalogService.*;

import java.math.BigDecimal;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.UUID;
import org.springframework.dao.DuplicateKeyException;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

@Service
class AdminShopService {
    private static final List<City> CITIES = List.of(new City("HANGZHOU", "杭州"), new City("SUZHOU", "苏州"),
        new City("SHAOXING", "绍兴"), new City("TAIZHOU", "台州"), new City("LUOYANG", "洛阳"));

    record IpOption(String code, String name, String cityCode) {}

    record Write(String id, String title, String cityCode, String cityName, String description, BigDecimal price,
                 BigDecimal originalPrice, String badge, String spec, List<String> galleryImages, String ipCode,
                 String coverImageUrl, String detailImageUrl, String purchaseUrl, BigDecimal sales, BigDecimal stock,
                 BigDecimal sortOrder, Boolean enabled, BigDecimal expectedVersion) {}

    record Item(String id, String title, String cityCode, String cityName, String description, BigDecimal price,
                BigDecimal originalPrice, String badge, String spec, List<String> galleryImages, String ipCode,
                String coverImageUrl, String detailImageUrl, String purchaseUrl, Integer sales, Integer stock,
                int sortOrder, boolean enabled, long version) {}

    record Page(List<Item> items, int total, int page, int pageSize, List<City> cities, List<IpOption> ipCodes) {}

    private final AdminAccess access;
    private final ShopCatalogService catalog;
    private final ShopProductOverrides overrides;
    private final ContentService content;
    private final JdbcTemplate db;

    AdminShopService(AdminAccess access, ShopCatalogService catalog, ShopProductOverrides overrides, ContentService content, JdbcTemplate db) {
        this.access = access;
        this.catalog = catalog;
        this.overrides = overrides;
        this.content = content;
        this.db = db;
    }

    Page list(String query, String city, String status, int page, int pageSize) {
        access.require("content:read");
        validatePage(page, pageSize);
        if (query.length() > 80 || !city.matches("[A-Za-z0-9_-]{0,32}")
            || !List.of("", "enabled", "disabled").contains(status)) throw invalid("商品筛选条件不正确");
        String keyword = query.strip().toLowerCase(Locale.ROOT);
        var entries = catalog.entries();
        List<Item> items = entries.values().stream().filter(entry -> !entry.deleted()).map(AdminShopService::item)
            .filter(item -> keyword.isEmpty() || item.id().contains(keyword)
                || item.title().toLowerCase(Locale.ROOT).contains(keyword)
                || (item.ipCode() != null && item.ipCode().toLowerCase(Locale.ROOT).contains(keyword))
                || item.badge().toLowerCase(Locale.ROOT).contains(keyword))
            .filter(item -> city.isEmpty() || item.cityCode().equalsIgnoreCase(city))
            .filter(item -> status.isEmpty() || item.enabled() == status.equals("enabled"))
            .sorted(Comparator.comparingInt(Item::sortOrder).thenComparing(Item::id)).toList();
        return new Page(slice(items, page, pageSize), items.size(), page, pageSize,
            cities(entries).entrySet().stream().map(entry -> new City(entry.getKey(), entry.getValue())).toList(),
            ipOptions(entries));
    }

    Item detail(String id) {
        access.require("content:read");
        return item(existing(id));
    }

    @Transactional
    Item create(Write command) {
        var actor = access.require("content:edit");
        String id = (command.id() == null || command.id().isBlank()) ? generateProductId() : command.id().strip();
        Product product = validated(id, command, null);
        if (catalog.entry(product.id()).isPresent()) throw duplicate();
        var entry = new ShopProductOverrides.Entry(product, !Boolean.FALSE.equals(command.enabled()), false, 1);
        try {
            overrides.insert(entry);
        } catch (DuplicateKeyException error) {
            throw duplicate();
        }
        content.audit(actor, "SHOP_PRODUCT_CREATE", product.id());
        return item(entry);
    }

    private String generateProductId() {
        for (int attempt = 0; attempt < 8; attempt++) {
            String candidate = "prd_" + UUID.randomUUID().toString().replace("-", "").substring(0, 12);
            if (catalog.entry(candidate).isEmpty()) return candidate;
        }
        throw new IllegalStateException("无法生成唯一商品 ID");
    }

    @Transactional
    Item update(String id, Write command) {
        var actor = access.require("content:edit");
        var before = existing(id);
        long version = expectedVersion(command.expectedVersion());
        if (before.version() != version) throw conflict();
        var product = validated(id, command, before.product());
        boolean enabled = command.enabled() == null ? before.enabled() : command.enabled();
        var entry = new ShopProductOverrides.Entry(product, enabled, false, version + 1);
        replace(entry, version);
        content.audit(actor, "SHOP_PRODUCT_UPDATE", id);
        return item(entry);
    }

    @Transactional
    void delete(String id, long version) {
        var actor = access.require("content:edit");
        var before = existing(id);
        if (version < 0) throw invalidProduct("缺少有效的商品版本");
        if (before.version() != version) throw conflict();
        replace(new ShopProductOverrides.Entry(before.product(), false, true, version + 1), version);
        content.audit(actor, "SHOP_PRODUCT_DELETE", id);
    }

    private ShopProductOverrides.Entry existing(String id) {
        return catalog.entry(id).filter(entry -> !entry.deleted()).orElseThrow(ShopCatalogService::notFound);
    }

    private void replace(ShopProductOverrides.Entry entry, long expectedVersion) {
        if (expectedVersion != 0) {
            if (!overrides.replace(entry, expectedVersion)) throw conflict();
            return;
        }
        try {
            overrides.insert(entry);
        } catch (DuplicateKeyException error) {
            throw conflict();
        }
    }

    private Product validated(String id, Write command, Product before) {
        try {
            require(validId(id) && (command.id() == null || command.id().isBlank() || command.id().strip().equals(id)),
                "商品 ID 须为 1–64 位小写字母、数字、下划线或横线，保存后不可修改");
            String title = command.title() == null ? null : command.title().strip();
            text(title, 80, false, "商品标题");
            String city = command.cityCode();
            String cityName = city == null ? null : cities(catalog.entries()).get(city);
            require(cityName != null && (command.cityName() == null || cityName.equals(command.cityName())), "请选择有效的商品城市");
            String description = command.description() == null ? "" : command.description().strip();
            description(description);
            String purchaseUrl = command.purchaseUrl() == null || command.purchaseUrl().isBlank() ? null : command.purchaseUrl().strip();
            purchase(purchaseUrl);
            productImage(command.coverImageUrl());
            productImage(command.detailImageUrl());
            BigDecimal originalPrice = optionalPrice(command.originalPrice());
            String badge = command.badge() == null ? "" : command.badge().strip();
            text(badge, 20, true, "卖点角标");
            String spec = command.spec() == null ? "" : command.spec().strip();
            text(spec, 120, true, "规格尺寸");
            List<String> galleryImages = galleryImages(command.galleryImages());
            String ipCode = ipCode(command.ipCode());
            Integer sales = integer(command.sales(), "销量");
            Integer stock = integer(command.stock(), "库存");
            Integer order = integer(command.sortOrder(), "排序");
            boolean sameCover = before != null && command.coverImageUrl().equals(before.coverImageUrl());
            boolean sameDetail = before != null && command.detailImageUrl().equals(before.detailImageUrl());
            return new Product(id, title, city, cityName, before == null ? "" : before.remark(),
                price(command.price()), command.coverImageUrl(), command.detailImageUrl(), purchaseUrl, order == null ? 0 : order,
                sameDetail ? before.cartHotspot() : hotspot(null), sameCover ? before.coverCrop() : crop(null),
                sameDetail ? before.detailCrop() : crop(null), sameDetail ? before.closeHotspot() : closeHotspot(null),
                description, sales, stock, originalPrice, badge, spec, galleryImages, ipCode);
        } catch (IllegalArgumentException error) {
            throw invalidProduct(error.getMessage());
        }
    }

    private static Map<String, String> cities(Map<String, ShopProductOverrides.Entry> entries) {
        var result = new LinkedHashMap<String, String>();
        CITIES.forEach(city -> result.put(city.code(), city.name()));
        entries.values().stream().map(ShopProductOverrides.Entry::product)
            .sorted(Comparator.comparing(Product::cityKey))
            .forEach(product -> result.putIfAbsent(product.cityKey(), product.cityName()));
        return result;
    }

    private List<IpOption> ipOptions(Map<String, ShopProductOverrides.Entry> entries) {
        var result = new LinkedHashMap<String, IpOption>();
        var codeByCity = new LinkedHashMap<String, String>();
        cities(entries).forEach((code, name) -> codeByCity.putIfAbsent(name, code));
        for (String draftJson : db.queryForList("SELECT draft FROM content_workspace WHERE id=1", String.class)) {
            var doc = content.parse(draftJson);
            for (var role : doc.path("characters")) {
                String code = role.path("code").asText("").strip().toUpperCase(Locale.ROOT);
                String name = role.path("name").asText("").strip();
                String cityName = role.path("brand").path("cityName").asText("").strip();
                String cityCode = codeByCity.getOrDefault(cityName, "");
                if (!code.isEmpty()) result.putIfAbsent(code, new IpOption(code, name.isEmpty() ? code : name, cityCode));
            }
        }
        entries.values().stream().filter(entry -> !entry.deleted()).map(ShopProductOverrides.Entry::product)
            .filter(product -> product.ipCode() != null)
            .sorted(Comparator.comparingInt(Product::sortOrder).thenComparing(Product::ipCode))
            .forEach(product -> result.putIfAbsent(product.ipCode(), new IpOption(product.ipCode(), product.title(), product.cityKey())));
        return List.copyOf(result.values());
    }

    private static Item item(ShopProductOverrides.Entry entry) {
        Product p = entry.product();
        return new Item(p.id(), p.title(), p.cityKey(), p.cityName(), p.description(), p.price(),
            p.originalPrice(), p.badge(), p.spec(), p.galleryImages(), p.ipCode(), p.coverImageUrl(),
            p.detailImageUrl(), p.purchaseUrl(), p.sales(), p.stock(), p.sortOrder(), entry.enabled(), entry.version());
    }

    private static Integer integer(BigDecimal value, String field) {
        if (value == null) return null;
        try {
            int number = value.intValueExact();
            if (number >= 0) return number;
        } catch (ArithmeticException error) {
            // Values outside the integer range are reported by the same field validation.
        }
        throw new IllegalArgumentException(field + "须为 0–2147483647 的整数");
    }

    private static long expectedVersion(BigDecimal value) {
        if (value != null) {
            try {
                long version = value.longValueExact();
                if (version >= 0) return version;
            } catch (ArithmeticException error) {
                // An absent or non-integral version cannot identify the edited record.
            }
        }
        throw invalidProduct("缺少有效的商品版本");
    }

    private static ShopFailure duplicate() { return new ShopFailure(409, "SHOP_PRODUCT_DUPLICATE", "该商品 ID 已使用，请更换 ID"); }
    private static ShopFailure conflict() { return new ShopFailure(409, "SHOP_VERSION_CONFLICT", "该商品已被更新，请重新读取后编辑"); }
    private static ShopFailure invalidProduct(String message) { return new ShopFailure(400, "INVALID_SHOP_PRODUCT", message); }
}
