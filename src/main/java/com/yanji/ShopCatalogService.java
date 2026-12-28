package com.yanji;

import com.fasterxml.jackson.annotation.JsonProperty;
import com.fasterxml.jackson.core.JsonParser;
import com.fasterxml.jackson.databind.DeserializationFeature;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import java.io.IOException;
import java.math.BigDecimal;
import java.net.URI;
import java.nio.file.Files;
import java.nio.file.Path;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.Comparator;
import java.util.HashSet;
import java.util.HexFormat;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Locale;
import java.util.Optional;
import java.util.Set;
import java.util.regex.Pattern;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.core.io.ClassPathResource;
import org.springframework.stereotype.Service;

/** Public shop uses the validated initial catalog and applied management edits. */
@Service
public class ShopCatalogService {
    private static final Pattern ID = Pattern.compile("[a-z0-9_-]{1,64}");
    private static final Pattern CITY = Pattern.compile("[A-Za-z0-9_-]{1,32}");
    private static final Pattern IP_CODE = Pattern.compile("[A-Za-z0-9_-]{1,64}");
    private static final Pattern BRAND_IP_ID = Pattern.compile("[a-f0-9]{32}");
    private static final Pattern IMAGE = Pattern.compile("/assets/[A-Za-z0-9][A-Za-z0-9_./-]*\\.(png|jpe?g|webp|avif)");
    private static final Set<String> PURCHASE_HOSTS = Set.of("e.tb.cn", "item.taobao.com", "detail.tmall.com");
    private static final Set<String> IMAGE_HOSTS = Set.of("assets.xinchengip.com", "bird.xinchengip.com", "api.xinchengip.com");
    private static final Pattern OSS_IMAGE = Pattern.compile("/(?:test/)?bird/v1/oss/uploads/[a-f0-9]{32}\\.(png|jpe?g|webp|avif)");
    private static final int MAX_BYTES = 2 * 1024 * 1024;
    private static final int MAX_GALLERY_IMAGES = 10;
    private final Map<String, ShopProductOverrides.Entry> baseline;
    private final List<Banner> banners;
    private final ObjectMapper mapper;
    private final ShopProductOverrides overrides;

    public record Product(String id, String title, String cityCode, String cityName, String remark,
                          BigDecimal price, String coverImageUrl, String detailImageUrl,
                          String purchaseUrl, int sortOrder, ImageRect cartHotspot, ImageRect coverCrop, ImageRect detailCrop,
                          ImageRect closeHotspot, String description, Integer sales, Integer stock,
                          BigDecimal originalPrice, String badge, String spec, List<String> galleryImages, String ipCode,
                          Long ipCodeDictId,
                          @JsonProperty(access = JsonProperty.Access.WRITE_ONLY) String brandIpId,
                          String weidianPath,
                          String wxStoreProductId) {
        public Product {
            cityCode = cityCode == null ? "" : cityCode.toLowerCase(Locale.ROOT);
            badge = badge == null ? "" : badge;
            spec = spec == null ? "" : spec;
            galleryImages = galleryImages == null ? List.of() : List.copyOf(galleryImages);
            ipCode = (ipCode == null || ipCode.isBlank()) ? null : ipCode.strip();
            ipCodeDictId = (ipCodeDictId == null || ipCodeDictId <= 0) ? null : ipCodeDictId;
            weidianPath = (weidianPath == null || weidianPath.isBlank()) ? null : weidianPath.strip();
            wxStoreProductId = (wxStoreProductId == null || wxStoreProductId.isBlank()) ? null : wxStoreProductId.strip();
        }

        @JsonProperty(value = "cityKey", access = JsonProperty.Access.READ_ONLY)
        public String cityKey() { return cityCode.toUpperCase(Locale.ROOT); }
    }
    public record ImageRect(Double left, Double top, Double width, Double height) {}
    private static final ImageRect DEFAULT_HOTSPOT = new ImageRect(0.08, 0.87, 0.84, 0.08);
    private static final ImageRect DEFAULT_CLOSE_HOTSPOT = new ImageRect(0.837, 0.0555, 0.085, 0.046);
    private static final ImageRect FULL_IMAGE = new ImageRect(0.0, 0.0, 1.0, 1.0);
    public record Banner(String id, String imageUrl, String alt) {}
    public record City(String code, String name) {}
    public record Page(List<Product> items, int total, int page, int pageSize, List<City> cities) {}
    public record BannerPage(List<Banner> items) {}
    record Catalog(int schemaVersion, List<ProductConfig> products, List<BannerConfig> banners) {}
    record ProductConfig(String id, String title, String cityCode, String cityName, String remark,
                         BigDecimal price, String coverImageUrl, String detailImageUrl,
                         String purchaseUrl, Integer sortOrder, Boolean enabled, ImageRect cartHotspot, ImageRect coverCrop, ImageRect detailCrop,
                         ImageRect closeHotspot, String description, Integer sales, Integer stock,
                         BigDecimal originalPrice, String badge, String spec, List<String> galleryImages, String ipCode,
                         Long ipCodeDictId, String brandIpId, String weidianPath, String wxStoreProductId) {}
    record BannerConfig(String id, String imageUrl, String alt, Integer sortOrder, Boolean enabled) {}
    private record Snapshot(Map<String, ShopProductOverrides.Entry> products, List<Banner> banners) {}

    @org.springframework.beans.factory.annotation.Autowired
    public ShopCatalogService(ObjectMapper mapper, @Value("${app.shop.catalog-file:}") String filename,
                              ObjectProvider<ShopProductOverrides> overrides) {
        this(mapper, readCatalog(""), filename == null || filename.isBlank() ? null : readCatalog(filename),
            overrides.getIfAvailable());
    }

    ShopCatalogService(ObjectMapper mapper, String filename) {
        this(mapper, readCatalog(""), filename == null || filename.isBlank() ? null : readCatalog(filename), null);
    }

    ShopCatalogService(ObjectMapper mapper, byte[] bytes) {
        this(mapper, bytes, null, null);
    }

    private ShopCatalogService(ObjectMapper mapper, byte[] bundledFile, byte[] externalFile, ShopProductOverrides overrides) {
        this.mapper = mapper;
        this.overrides = overrides;
        Snapshot bundled = parseCatalog(bundledFile, Map.of());
        Snapshot effective = externalFile == null ? bundled : parseCatalog(externalFile, bundled.products());
        baseline = effective.products();
        banners = effective.banners();
    }

    private Snapshot parseCatalog(byte[] bytes, Map<String, ShopProductOverrides.Entry> bundled) {
        try {
            require(bytes.length <= MAX_BYTES, "商城配置超过 2 MB");
            var strict = mapper.copy().enable(DeserializationFeature.FAIL_ON_UNKNOWN_PROPERTIES)
                .enable(DeserializationFeature.FAIL_ON_TRAILING_TOKENS)
                .disable(DeserializationFeature.ACCEPT_FLOAT_AS_INT)
                .enable(JsonParser.Feature.STRICT_DUPLICATE_DETECTION);
            // Bind numbers directly to the DTO so prices keep the JSON decimal precision.
            Catalog config = strict.readValue(bytes, Catalog.class);
            JsonNode raw = strict.readTree(bytes);
            require(config != null && config.schemaVersion() == 1, "商城配置 schemaVersion 必须为 1");
            require(config.products() != null && config.products().size() <= 5000, "商城配置 products 必须为数组且不超过 5000 项");
            require(config.banners() != null && config.banners().size() <= 20, "商城配置 banners 必须为数组且不超过 20 项");
            Set<String> productIds = new HashSet<>(), bannerIds = new HashSet<>();
            Map<String, String> cityNames = new LinkedHashMap<>();
            for (ProductConfig p : config.products()) {
                require(p != null, "商品不可为空");
                require(validId(p.id()) && productIds.add(p.id()), "商品 ID 必须唯一，且为 1–64 位小写字母、数字、下划线或横线");
                text(p.title(), 80, false, "商品标题");
                require(p.cityCode() != null && CITY.matcher(p.cityCode()).matches(), "商品城市编码格式不正确");
                text(p.cityName(), 32, false, "城市名称");
                String previous = cityNames.putIfAbsent(p.cityCode().toLowerCase(Locale.ROOT), p.cityName());
                require(previous == null || previous.equals(p.cityName()), "相同城市编码必须使用相同城市名称");
                text(p.remark(), 80, true, "商品备注");
                if (p.description() != null) description(p.description());
                require((p.sales() == null || p.sales() >= 0) && (p.stock() == null || p.stock() >= 0), "销量和库存须为非负整数");
                price(p.price()); optionalPrice(p.originalPrice());
                text(p.badge(), 20, true, "卖点角标");
                text(p.spec(), 120, true, "规格尺寸");
                galleryImages(p.galleryImages());
                ipCode(p.ipCode());
                require(p.brandIpId() == null || validBrandIpId(p.brandIpId()), "品牌 IP ID 格式不正确");
                productImage(p.coverImageUrl()); productImage(p.detailImageUrl()); purchase(p.purchaseUrl());
                weidianPath(p.weidianPath());
            }
            for (BannerConfig b : config.banners()) {
                require(b != null, "轮播图不可为空");
                require(validId(b.id()) && bannerIds.add(b.id()), "轮播图 ID 必须唯一且格式正确");
                image(b.imageUrl()); text(b.alt(), 120, false, "轮播图替代文字"); order(b.sortOrder());
            }
            var initial = new LinkedHashMap<String, ShopProductOverrides.Entry>();
            // External operators may deliberately leave products out of the storefront.
            bundled.forEach((id, entry) -> initial.put(id,
                new ShopProductOverrides.Entry(entry.product(), false, false, 0)));
            for (int index = 0; index < config.products().size(); index++) {
                ProductConfig p = config.products().get(index);
                String remark = p.remark() == null ? "" : p.remark();
                var bundledEntry = bundled.get(p.id());
                Product seed = bundledEntry == null ? null : bundledEntry.product();
                JsonNode configured = raw.path("products").get(index);
                var item = new Product(p.id(), p.title(), p.cityCode(), p.cityName(), remark,
                    price(p.price()), p.coverImageUrl(), p.detailImageUrl(), p.purchaseUrl(), order(p.sortOrder()), hotspot(p.cartHotspot()),
                    crop(p.coverCrop()), crop(p.detailCrop()), closeHotspot(p.closeHotspot()),
                    p.description() == null ? remark : p.description(),
                    seed != null && !configured.has("sales") ? seed.sales() : p.sales(),
                    seed != null && !configured.has("stock") ? seed.stock() : p.stock(),
                    seed != null && !configured.has("originalPrice") ? seed.originalPrice() : optionalPrice(p.originalPrice()),
                    seed != null && !configured.has("badge") ? seed.badge() : p.badge(),
                    seed != null && !configured.has("spec") ? seed.spec() : p.spec(),
                    seed != null && !configured.has("galleryImages") ? seed.galleryImages() : galleryImages(p.galleryImages()),
                    seed != null && !configured.has("ipCode") ? seed.ipCode() : ipCode(p.ipCode()),
                    seed != null && !configured.has("ipCodeDictId") ? seed.ipCodeDictId() : p.ipCodeDictId(),
                    seed != null && !configured.has("brandIpId") ? seed.brandIpId() : p.brandIpId(),
                    seed != null && !configured.has("weidianPath") ? seed.weidianPath() : weidianPath(p.weidianPath()),
                    seed != null && !configured.has("wxStoreProductId") ? seed.wxStoreProductId() : wxStoreProductId(p.wxStoreProductId()));
                initial.put(item.id(), new ShopProductOverrides.Entry(item, !Boolean.FALSE.equals(p.enabled()), false, 0));
            }
            var visibleBanners = config.banners().stream().filter(b -> !Boolean.FALSE.equals(b.enabled()))
                .sorted(Comparator.comparingInt((BannerConfig b) -> order(b.sortOrder())).thenComparing(BannerConfig::id))
                .map(b -> new Banner(b.id(), b.imageUrl(), b.alt())).toList();
            return new Snapshot(Map.copyOf(initial), visibleBanners);
        } catch (IOException | IllegalArgumentException error) {
            throw new IllegalStateException("商城配置无效：" + error.getMessage(), error);
        }
    }

    public Page products(String city, String sort, int page, int pageSize) {
        validatePage(page, pageSize);
        if (city != null && !city.isEmpty() && !CITY.matcher(city).matches()) throw invalid("城市编码格式不正确");
        Comparator<Product> ordering = switch (sort) {
            case "default" -> Comparator.comparingInt(Product::sortOrder).thenComparing(Product::id);
            case "priceAsc" -> Comparator.comparing(Product::price).thenComparingInt(Product::sortOrder).thenComparing(Product::id);
            case "priceDesc" -> Comparator.comparing(Product::price).reversed().thenComparingInt(Product::sortOrder).thenComparing(Product::id);
            default -> throw invalid("排序仅支持 default、priceAsc、priceDesc");
        };
        List<Product> products = entries().values().stream().filter(entry -> entry.enabled() && !entry.deleted())
            .map(ShopProductOverrides.Entry::product)
            .sorted(Comparator.comparingInt(Product::sortOrder).thenComparing(Product::id)).toList();
        Map<String, City> cities = new LinkedHashMap<>();
        products.forEach(p -> cities.putIfAbsent(p.cityCode(), new City(p.cityCode(), p.cityName())));
        List<Product> matching = products.stream().filter(p -> city == null || city.isEmpty() || p.cityCode().equalsIgnoreCase(city)).sorted(ordering).toList();
        return new Page(slice(matching, page, pageSize), matching.size(), page, pageSize, List.copyOf(cities.values()));
    }

    public Product product(String id) {
        return entry(id).filter(e -> e.enabled() && !e.deleted()).map(ShopProductOverrides.Entry::product)
            .orElseThrow(ShopCatalogService::notFound);
    }

    public BannerPage banners() { return new BannerPage(banners); }

    Map<String, ShopProductOverrides.Entry> entries() {
        var result = new LinkedHashMap<>(baseline);
        if (overrides != null) overrides.list().forEach(entry -> result.put(entry.product().id(), entry));
        return result;
    }

    // The caller holds the content_workspace row lock, also required by new bindings.
    boolean hasExplicitBrandIpLink(String id) {
        var result = new LinkedHashMap<>(baseline);
        if (overrides != null) overrides.listForUpdate().forEach(entry -> result.put(entry.product().id(), entry));
        return result.values().stream().anyMatch(entry -> !entry.deleted() && id.equals(entry.product().brandIpId()));
    }

    Optional<ShopProductOverrides.Entry> entry(String id) {
        if (!validId(id)) return Optional.empty();
        return overrides == null ? Optional.ofNullable(baseline.get(id))
            : overrides.find(id).or(() -> Optional.ofNullable(baseline.get(id)));
    }

    static void validatePage(int page, int pageSize) {
        if (page < 1 || pageSize < 1 || pageSize > 100) throw invalid("页码须大于 0，每页数量须为 1–100");
    }

    static <T> List<T> slice(List<T> items, int page, int pageSize) {
        int from = (int) Math.min(((long) page - 1) * pageSize, items.size());
        return List.copyOf(items.subList(from, Math.min(from + pageSize, items.size())));
    }

    String representationTag(Object body) {
        try {
            // Hash the selected representation, including paging and all currently visible product fields.
            // A weak validator remains correct when Nginx applies a different transfer encoding.
            byte[] hash = MessageDigest.getInstance("SHA-256").digest(mapper.writeValueAsBytes(body));
            return "W/\"" + HexFormat.of().formatHex(hash) + "\"";
        } catch (IOException | NoSuchAlgorithmException error) {
            throw new IllegalStateException("商城响应摘要无法生成", error);
        }
    }

    private static byte[] readCatalog(String filename) {
        try {
            if (filename == null || filename.isBlank()) {
                try (var stream = new ClassPathResource("shop/catalog.json").getInputStream()) { return stream.readNBytes(MAX_BYTES + 1); }
            }
            Path file = Path.of(filename);
            require(Files.isRegularFile(file) && Files.size(file) <= MAX_BYTES, "商城配置文件不存在、不是文件或超过 2 MB");
            try (var stream = Files.newInputStream(file)) { return stream.readNBytes(MAX_BYTES + 1); }
        } catch (IOException | IllegalArgumentException error) {
            throw new IllegalStateException("商城配置无法读取", error);
        }
    }
    static boolean validId(String value) { return value != null && ID.matcher(value).matches(); }
    static boolean validBrandIpId(String value) { return value != null && BRAND_IP_ID.matcher(value).matches(); }
    static void require(boolean value, String message) { if (!value) throw new IllegalArgumentException(message); }
    private static int order(Integer value) { require(value == null || value >= 0, "sortOrder 不可为负数"); return value == null ? 0 : value; }
    static void text(String value, int max, boolean optional, String field) {
        if (value == null && optional) return;
        require(value != null && (optional || !value.isBlank()) && value.length() <= max
            && value.chars().noneMatch(Character::isISOControl), field + "长度或内容不正确");
    }
    static void description(String value) {
        require(value.length() <= 500 && value.chars().noneMatch(c -> Character.isISOControl(c) && c != '\n' && c != '\r' && c != '\t'),
            "商品描述最多 500 字，且不能包含无效控制字符");
    }
    private static void image(String value) {
        require(value != null && value.length() <= 1024 && IMAGE.matcher(value).matches()
            && !value.contains("..") && !value.contains("//"), "图片须为同站点 /assets/ 下的 PNG/JPG/WebP/AVIF 路径");
    }
    static void productImage(String value) {
        String message = "商品图片须使用公开素材 HTTPS 地址或同站点 /assets/ 图片路径";
        require(value != null && value.length() <= 1024, message);
        if (IMAGE.matcher(value).matches()) {
            image(value);
            return;
        }
        URI uri = URI.create(value);
        String path = uri.getRawPath();
        require("https".equals(uri.getScheme()) && uri.getHost() != null && IMAGE_HOSTS.contains(uri.getHost())
            && uri.getUserInfo() == null && (uri.getPort() == -1 || uri.getPort() == 443) && uri.getRawQuery() == null
            && uri.getRawFragment() == null && path != null && !path.contains("..") && !path.contains("//")
            && (IMAGE.matcher(path).matches() || OSS_IMAGE.matcher(path).matches()), message);
    }

    static BigDecimal price(BigDecimal price) {
        require(price != null && price.signum() > 0 && price.scale() <= 2
            && price.compareTo(new BigDecimal("999999.99")) <= 0, "商品价格须为元，范围 0.01–999999.99，最多两位小数");
        return price.setScale(2);
    }

    static BigDecimal optionalPrice(BigDecimal price) {
        if (price == null) return null;
        require(price.signum() > 0 && price.scale() <= 2
            && price.compareTo(new BigDecimal("999999.99")) <= 0, "划线原价须为元，范围 0.01–999999.99，最多两位小数");
        return price.setScale(2);
    }

    static List<String> galleryImages(List<String> images) {
        if (images == null || images.isEmpty()) return List.of();
        require(images.size() <= MAX_GALLERY_IMAGES, "轮播图最多配置 " + MAX_GALLERY_IMAGES + " 张");
        var cleaned = new java.util.ArrayList<String>(images.size());
        for (String image : images) {
            require(image != null && !image.isBlank(), "轮播图地址不能为空");
            String trimmed = image.strip();
            productImage(trimmed);
            cleaned.add(trimmed);
        }
        return List.copyOf(cleaned);
    }

    static String ipCode(String value) {
        if (value == null || value.isBlank()) return null;
        String normalized = value.strip();
        require(IP_CODE.matcher(normalized).matches(), "IP CODE 须为 1–64 位字母、数字、下划线或横线（如 ZJ-HZ-GUIHUA）");
        return normalized;
    }

    static ImageRect hotspot(ImageRect value) { return rectangle(value, DEFAULT_HOTSPOT); }
    static ImageRect closeHotspot(ImageRect value) { return rectangle(value, DEFAULT_CLOSE_HOTSPOT); }
    static ImageRect crop(ImageRect value) { return rectangle(value, FULL_IMAGE); }
    private static ImageRect rectangle(ImageRect value, ImageRect fallback) {
        if (value == null) return fallback;
        require(value.left() != null && value.top() != null && value.width() != null && value.height() != null
            && Double.isFinite(value.left()) && Double.isFinite(value.top()) && Double.isFinite(value.width()) && Double.isFinite(value.height())
            && value.left() >= 0 && value.top() >= 0 && value.width() > 0 && value.height() > 0
            && value.left() + value.width() <= 1 && value.top() + value.height() <= 1, "图片裁剪及按钮热点须为图片范围内有效的 0–1 比例坐标");
        return value;
    }
    static void purchase(String value) {
        if (value == null) return;
        text(value, 2048, false, "淘宝链接");
        URI uri = URI.create(value);
        require("https".equals(uri.getScheme()) && uri.getHost() != null && PURCHASE_HOSTS.contains(uri.getHost()) && uri.getUserInfo() == null
            && (uri.getPort() == -1 || uri.getPort() == 443), "购买链接须为受支持的 HTTPS 淘宝域名");
    }
    static String weidianPath(String value) {
        if (value == null || value.isBlank()) return null;
        String trimmed = value.strip();
        text(trimmed, 256, false, "微店商品 Path");
        String lower = trimmed.toLowerCase(Locale.ROOT);
        require(!lower.startsWith("http://") && !lower.startsWith("https://"),
            "微店商品 Path 须为小程序页面路径（如 pages/item/index?itemId=...），请勿填写网页链接");
        return trimmed;
    }
    static String wxStoreProductId(String value) {
        if (value == null || value.isBlank()) return null;
        String trimmed = value.strip();
        require(trimmed.matches("[A-Za-z0-9_-]{1,64}"), "微信小店商品 ID 须为 1-64 位数字或字母（如 10001780481827）");
        return trimmed;
    }
    static ShopFailure invalid(String message) { return new ShopFailure(400, "INVALID_SHOP_QUERY", message); }
    static ShopFailure notFound() { return new ShopFailure(404, "SHOP_PRODUCT_NOT_FOUND", "商品不存在或已下架"); }
    public static final class ShopFailure extends RuntimeException {
        final int status; final String code;
        ShopFailure(int status, String code, String message) { super(message); this.status = status; this.code = code; }
    }
}
