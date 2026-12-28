package com.yanji;

import static com.yanji.ShopCatalogService.*;

import com.fasterxml.jackson.core.JsonParser;
import com.fasterxml.jackson.core.JsonToken;
import com.fasterxml.jackson.databind.DeserializationContext;
import com.fasterxml.jackson.databind.JsonDeserializer;
import com.fasterxml.jackson.databind.annotation.JsonDeserialize;
import java.io.IOException;
import java.math.BigDecimal;
import java.util.Comparator;
import java.util.HashSet;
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
    private static final List<City> CITIES = List.of(new City("ZJ-HZ", "杭州"), new City("JS-SZ", "苏州"),
        new City("ZJ-SX", "绍兴"), new City("ZJ-TZ", "台州"), new City("HA-LY", "洛阳"),
        new City("AH-HS", "黄山"), new City("JS-YZ", "扬州"));

    record IpOption(String code, String name, String cityCode, String brandIpId, Long ipCodeDictId) {}

    private record BrandLinks(Map<String, IpOption> byId, Map<String, IpOption> byCode, Map<Long, String> dictById) {
        IpOption resolve(Product product) {
            if (product.brandIpId() != null) return byId.get(product.brandIpId());
            String code = resolveCode(product);
            return code == null ? null : byCode.get(code.toLowerCase(Locale.ROOT));
        }
        String resolveCode(Product product) {
            if (product.ipCodeDictId() != null) {
                String live = dictById.get(product.ipCodeDictId());
                if (live != null) return live;
            }
            return product.ipCode();
        }
        Long resolveDictId(Product product) {
            if (product.ipCodeDictId() != null && dictById.containsKey(product.ipCodeDictId())) {
                return product.ipCodeDictId();
            }
            if (product.ipCode() != null) {
                for (var e : dictById.entrySet()) {
                    if (e.getValue() != null && e.getValue().equalsIgnoreCase(product.ipCode())) return e.getKey();
                }
            }
            return null;
        }
    }

    record BrandLink(String id) {}

    static final class BrandLinkInput extends JsonDeserializer<BrandLink> {
        @Override
        public BrandLink deserialize(JsonParser parser, DeserializationContext context) throws IOException {
            if (parser.hasToken(JsonToken.VALUE_STRING)) return new BrandLink(parser.getText());
            return context.reportInputMismatch(BrandLink.class, "品牌 IP ID 须为字符串或 null");
        }

        // A client using the pre-link DTO can save other fields without dropping a saved association.
        @Override public BrandLink getAbsentValue(DeserializationContext context) { return null; }
        @Override public BrandLink getNullValue(DeserializationContext context) { return new BrandLink(null); }
    }

    record Write(String id, String title, String cityCode, String cityName, String description, BigDecimal price,
                 BigDecimal originalPrice, String badge, String spec, List<String> galleryImages, String ipCode, Long ipCodeDictId,
                 @JsonDeserialize(using = BrandLinkInput.class) BrandLink brandIpId,
                 String coverImageUrl, String detailImageUrl, String purchaseUrl, String weidianPath, String wxStoreProductId,
                 BigDecimal sales, BigDecimal stock,
                 BigDecimal sortOrder, Boolean enabled, BigDecimal expectedVersion) {}

    record Status(Boolean enabled, BigDecimal expectedVersion) {}

    record Item(String id, String title, String cityCode, String cityName, String description, BigDecimal price,
                BigDecimal originalPrice, String badge, String spec, List<String> galleryImages, String ipCode, Long ipCodeDictId,
                String brandIpId, String brandIpCode, String resolvedBrandIpId,
                String coverImageUrl, String detailImageUrl, String purchaseUrl, String weidianPath, String wxStoreProductId,
                Integer sales, Integer stock,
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

    Page list(String query, String city, String status, String brandId, String code, int page, int pageSize) {
        access.require("content:read");
        validatePage(page, pageSize);
        if (query.length() > 80 || !city.matches("[A-Za-z0-9_-]{0,32}")
            || !List.of("", "enabled", "disabled").contains(status)
            || (!brandId.isEmpty() && !validBrandIpId(brandId))
            || !code.matches("[A-Za-z0-9_-]{0,64}")) throw invalid("商品筛选条件不正确");
        String keyword = query.strip().toLowerCase(Locale.ROOT);
        var entries = catalog.entries();
        BrandLinks links = brandLinks();
        List<Item> items = entries.values().stream().filter(entry -> !entry.deleted()).map(entry -> item(entry, links))
            .filter(item -> keyword.isEmpty() || item.id().contains(keyword)
                || item.title().toLowerCase(Locale.ROOT).contains(keyword)
                || (item.ipCode() != null && item.ipCode().toLowerCase(Locale.ROOT).contains(keyword))
                || item.badge().toLowerCase(Locale.ROOT).contains(keyword))
            .filter(item -> city.isEmpty() || item.cityCode().equalsIgnoreCase(city))
            .filter(item -> status.isEmpty() || item.enabled() == status.equals("enabled"))
            .filter(item -> brandId.isEmpty() || brandId.equals(item.brandIpId()))
            .filter(item -> code.isEmpty() || code.equalsIgnoreCase(item.ipCode()))
            .sorted(Comparator.comparingInt(Item::sortOrder).thenComparing(Item::id)).toList();
        return new Page(slice(items, page, pageSize), items.size(), page, pageSize,
            cities(entries).entrySet().stream().map(entry -> new City(entry.getKey(), entry.getValue())).toList(),
            ipOptions(entries, links));
    }

    Item detail(String id) {
        access.require("content:read");
        return item(existing(id), brandLinks());
    }

    @Transactional
    Item create(Write command) {
        var actor = access.require("content:edit");
        BrandLinks links = brandLinksForWrite(command);
        String id = (command.id() == null || command.id().isBlank()) ? generateProductId() : command.id().strip();
        Product product = validated(id, command, null, links);
        if (catalog.entry(product.id()).isPresent()) throw duplicate();
        var entry = new ShopProductOverrides.Entry(product, Boolean.TRUE.equals(command.enabled()), false, 1);
        try {
            overrides.insert(entry);
        } catch (DuplicateKeyException error) {
            throw duplicate();
        }
        content.audit(actor, "SHOP_PRODUCT_CREATE", product.id());
        return item(entry, links);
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
        BrandLinks links = brandLinksForWrite(command);
        var before = existing(id);
        long version = expectedVersion(command.expectedVersion());
        if (before.version() != version) throw conflict();
        var product = validated(id, command, before.product(), links);
        boolean enabled = command.enabled() == null ? before.enabled() : command.enabled();
        var entry = new ShopProductOverrides.Entry(product, enabled, false, version + 1);
        replace(entry, version);
        content.audit(actor, "SHOP_PRODUCT_UPDATE", id);
        return item(entry, links);
    }

    @Transactional
    Item status(String id, Status command) {
        var actor = access.require("content:edit");
        var before = existing(id);
        long version = expectedVersion(command.expectedVersion());
        if (before.version() != version) throw conflict();
        if (command.enabled() == null) throw invalidProduct("请选择商品上下架状态");
        if (before.enabled() == command.enabled()) return item(before, brandLinks());
        var entry = new ShopProductOverrides.Entry(before.product(), command.enabled(), false, version + 1);
        if (version == 0) replace(entry, version);
        else if (!overrides.replaceStatus(entry, version)) throw conflict();
        content.audit(actor, "SHOP_PRODUCT_STATUS", id);
        return item(entry, brandLinks());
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

    private Product validated(String id, Write command, Product before, BrandLinks links) {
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
            String weidianPath = weidianPath(command.weidianPath());
            String wxStoreProductId = wxStoreProductId(command.wxStoreProductId());
            productImage(command.coverImageUrl());
            productImage(command.detailImageUrl());
            BigDecimal originalPrice = optionalPrice(command.originalPrice());
            String badge = command.badge() == null ? "" : command.badge().strip();
            text(badge, 20, true, "卖点角标");
            String spec = command.spec() == null ? "" : command.spec().strip();
            text(spec, 120, true, "规格尺寸");
            List<String> galleryImages = galleryImages(command.galleryImages());
            String brandIpId = before == null ? null : before.brandIpId();
            if (command.brandIpId() != null) brandIpId = command.brandIpId().id();
            IpOption selected = brandIpId == null ? null : links.byId().get(brandIpId);
            if (command.brandIpId() != null && brandIpId != null) {
                require(validBrandIpId(brandIpId), "品牌 IP ID 格式不正确");
                if (selected == null && (before == null || !brandIpId.equals(before.brandIpId()))) {
                    throw new ShopFailure(400, "SHOP_BRAND_IP_NOT_FOUND", "关联的品牌 IP 已不存在");
                }
            }
            Long ipCodeDictId = command.ipCodeDictId();
            String ipCode;
            if (ipCodeDictId != null && ipCodeDictId > 0) {
                String dictVal = links.dictById().get(ipCodeDictId);
                require(dictVal != null && !dictVal.isBlank(), "所选 IP 编码字典项不存在或已停用");
                ipCode = dictVal;
            } else {
                ipCodeDictId = null;
                ipCode = ipCode(command.ipCode());
                if (ipCode != null) {
                    for (var e : links.dictById().entrySet()) {
                        if (e.getValue() != null && e.getValue().equalsIgnoreCase(ipCode)) {
                            ipCodeDictId = e.getKey();
                            ipCode = e.getValue();
                            break;
                        }
                    }
                }
            }
            Integer sales = integer(command.sales(), "销量");
            Integer stock = integer(command.stock(), "库存");
            Integer order = integer(command.sortOrder(), "排序");
            boolean sameCover = before != null && command.coverImageUrl().equals(before.coverImageUrl());
            boolean sameDetail = before != null && command.detailImageUrl().equals(before.detailImageUrl());
            return new Product(id, title, city, cityName, before == null ? "" : before.remark(),
                price(command.price()), command.coverImageUrl(), command.detailImageUrl(), purchaseUrl, order == null ? 0 : order,
                sameDetail ? before.cartHotspot() : hotspot(null), sameCover ? before.coverCrop() : crop(null),
                sameDetail ? before.detailCrop() : crop(null), sameDetail ? before.closeHotspot() : closeHotspot(null),
                description, sales, stock, originalPrice, badge, spec, galleryImages, ipCode, ipCodeDictId, brandIpId, weidianPath, wxStoreProductId);
        } catch (IllegalArgumentException error) {
            throw invalidProduct(error.getMessage());
        }
    }

    private static Map<String, String> cities(Map<String, ShopProductOverrides.Entry> entries) {
        var result = new LinkedHashMap<String, String>();
        CITIES.forEach(city -> result.put(city.code(), city.name()));
        BrandCityCodes.names().stream().sorted().forEach(name -> result.putIfAbsent(BrandCityCodes.code(name), name));
        entries.values().stream().map(ShopProductOverrides.Entry::product)
            .sorted(Comparator.comparing(Product::cityKey))
            .forEach(product -> result.putIfAbsent(product.cityKey(), product.cityName()));
        return result;
    }

    private BrandLinks brandLinks() {
        return brandLinks(db.queryForList("SELECT draft FROM content_workspace WHERE id=1", String.class));
    }

    private BrandLinks brandLinksForWrite(Write command) {
        if (command.brandIpId() == null || command.brandIpId().id() == null) return brandLinks();
        // Read the locked row itself so that authentication's earlier reads cannot hide a concurrent removal.
        return brandLinks(db.queryForList("SELECT draft FROM content_workspace WHERE id=1 FOR UPDATE", String.class));
    }

    private Map<Long, String> birdIpDictById() {
        var map = new LinkedHashMap<Long, String>();
        db.query("SELECT dict_code, dict_value FROM sys_dict_data WHERE dict_type = 'bird_ip_code' AND status = '0'",
            rs -> { map.put(rs.getLong(1), rs.getString(2)); });
        return map;
    }

    private BrandLinks brandLinks(List<String> drafts) {
        var dictById = birdIpDictById();
        var byCode = new LinkedHashMap<String, IpOption>();
        var byId = new LinkedHashMap<String, IpOption>();
        var ambiguousCodes = new HashSet<String>();
        for (String draftJson : drafts) {
            var doc = content.parse(draftJson);
            for (var role : doc.path("characters")) {
                String id = role.path("id").asText("");
                if (!validBrandIpId(id)) continue;
                Long dictId = (role.hasNonNull("ipCodeDictId") && role.get("ipCodeDictId").isIntegralNumber())
                    ? role.get("ipCodeDictId").longValue() : null;
                String code = (dictId != null && dictById.containsKey(dictId))
                    ? dictById.get(dictId) : role.path("code").asText("").strip();
                if (dictId == null && !code.isEmpty()) {
                    for (var e : dictById.entrySet()) {
                        if (e.getValue() != null && e.getValue().equalsIgnoreCase(code)) {
                            dictId = e.getKey();
                            code = e.getValue();
                            break;
                        }
                    }
                }
                String name = role.path("name").asText("").strip();
                String cityName = role.path("brand").path("cityName").asText("").strip();
                String cityCode = java.util.Objects.toString(BrandCityCodes.code(cityName), "");
                var option = new IpOption(code, name.isEmpty() ? (code.isEmpty() ? id : code) : name, cityCode, id, dictId);
                byId.putIfAbsent(id, option);
                if (!code.isEmpty()) {
                    String lower = code.toLowerCase(Locale.ROOT);
                    if (byCode.putIfAbsent(lower, option) != null) ambiguousCodes.add(lower);
                }
            }
        }
        ambiguousCodes.forEach(byCode::remove);
        return new BrandLinks(byId, byCode, dictById);
    }

    private static List<IpOption> ipOptions(Map<String, ShopProductOverrides.Entry> entries, BrandLinks links) {
        var result = new java.util.ArrayList<>(links.byId().values());
        var representedCodes = new HashSet<String>();
        links.byId().values().forEach(option -> {
            if (option.code() != null && !option.code().isEmpty()) representedCodes.add(option.code().toLowerCase(Locale.ROOT));
        });
        entries.values().stream().filter(entry -> !entry.deleted()).map(ShopProductOverrides.Entry::product)
            .filter(product -> product.brandIpId() == null && links.resolveCode(product) != null)
            .sorted(Comparator.comparingInt(Product::sortOrder).thenComparing(p -> links.resolveCode(p)))
            .filter(product -> representedCodes.add(links.resolveCode(product).toLowerCase(Locale.ROOT)))
            .forEach(product -> result.add(new IpOption(links.resolveCode(product), product.title(), product.cityKey(), null, links.resolveDictId(product))));
        return List.copyOf(result);
    }

    private static Item item(ShopProductOverrides.Entry entry, BrandLinks links) {
        Product p = entry.product();
        IpOption linked = links.resolve(p);
        String resolvedCode = links.resolveCode(p);
        Long resolvedDictId = links.resolveDictId(p);
        return new Item(p.id(), p.title(), p.cityKey(), p.cityName(), p.description(), p.price(),
            p.originalPrice(), p.badge(), p.spec(), p.galleryImages(), resolvedCode, resolvedDictId,
            p.brandIpId(), linked == null || linked.code().isEmpty() ? null : linked.code(), linked == null ? null : linked.brandIpId(), p.coverImageUrl(),
            p.detailImageUrl(), p.purchaseUrl(), p.weidianPath(), p.wxStoreProductId(), p.sales(), p.stock(), p.sortOrder(), entry.enabled(), entry.version());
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
