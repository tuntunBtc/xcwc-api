package com.yanji;

import java.awt.Graphics2D;
import java.awt.RenderingHints;
import java.awt.image.BufferedImage;
import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.util.*;
import java.util.concurrent.ConcurrentHashMap;
import javax.imageio.IIOImage;
import javax.imageio.ImageIO;
import javax.imageio.ImageWriteParam;
import javax.imageio.ImageWriter;
import javax.imageio.stream.ImageOutputStream;
import org.springframework.http.*;
import org.springframework.web.bind.annotation.*;

@RestController
public class ContentController {
    private static final int MAX_THUMB_CACHE = 128;
    record CachedThumb(byte[] bytes, String mime) {}
    private final ContentService content;
    private final Map<String, CachedThumb> thumbCache = new ConcurrentHashMap<>();

    public ContentController(ContentService content){this.content=content;}
    @GetMapping("/bird/v1/content") public Map<String,Object> config(){return content.publicConfig();}
    @GetMapping("/bird/v1/content/characters/{id}") public Map<String,Object> character(@PathVariable String id){return content.publicCharacter(id);}

    @GetMapping("/bird/v1/content/assets/{id}")
    public ResponseEntity<byte[]> asset(@PathVariable String id,
                                        @RequestParam(value = "w", required = false) Integer w) {
        String mime = (String) content.assetRow(id).get("mime");
        byte[] bytes = content.readAsset(id, false, null);
        if (w != null && mime != null && mime.startsWith("image/") && !mime.contains("gif")) {
            int target = Math.max(64, Math.min(1080, w));
            String key = id + ":" + target;
            CachedThumb cached = thumbCache.get(key);
            if (cached == null) {
                cached = buildThumbnail(bytes, mime, target);
                if (thumbCache.size() >= MAX_THUMB_CACHE) thumbCache.clear();
                thumbCache.put(key, cached);
            }
            bytes = cached.bytes();
            mime = cached.mime();
        }
        return ResponseEntity.ok()
            .contentType(MediaType.parseMediaType(mime))
            .header("Cache-Control", "public, max-age=31536000, immutable")
            .body(bytes);
    }

    static CachedThumb buildThumbnail(byte[] original, String mime, int maxDim) {
        try {
            BufferedImage src = ImageIO.read(new ByteArrayInputStream(original));
            if (src == null) return new CachedThumb(original, mime);
            int sw = src.getWidth(), sh = src.getHeight();
            if (sw <= maxDim && sh <= maxDim) return new CachedThumb(original, mime);
            double scale = Math.min((double) maxDim / sw, (double) maxDim / sh);
            int tw = Math.max(1, (int) Math.round(sw * scale));
            int th = Math.max(1, (int) Math.round(sh * scale));
            boolean hasAlpha = src.getColorModel() != null && src.getColorModel().hasAlpha();
            BufferedImage dst = new BufferedImage(tw, th, hasAlpha ? BufferedImage.TYPE_INT_ARGB : BufferedImage.TYPE_INT_RGB);
            Graphics2D g = dst.createGraphics();
            g.setRenderingHint(RenderingHints.KEY_INTERPOLATION, RenderingHints.VALUE_INTERPOLATION_BICUBIC);
            g.setRenderingHint(RenderingHints.KEY_RENDERING, RenderingHints.VALUE_RENDER_QUALITY);
            g.setRenderingHint(RenderingHints.KEY_ANTIALIASING, RenderingHints.VALUE_ANTIALIAS_ON);
            g.drawImage(src, 0, 0, tw, th, null);
            g.dispose();
            ByteArrayOutputStream out = new ByteArrayOutputStream();
            if (hasAlpha) {
                ImageIO.write(dst, "png", out);
                byte[] resized = out.toByteArray();
                return resized.length < original.length ? new CachedThumb(resized, "image/png") : new CachedThumb(original, mime);
            }
            Iterator<ImageWriter> writers = ImageIO.getImageWritersByFormatName("jpeg");
            if (writers.hasNext()) {
                ImageWriter writer = writers.next();
                try (ImageOutputStream ios = ImageIO.createImageOutputStream(out)) {
                    writer.setOutput(ios);
                    ImageWriteParam param = writer.getDefaultWriteParam();
                    param.setCompressionMode(ImageWriteParam.MODE_EXPLICIT);
                    param.setCompressionQuality(0.84f);
                    writer.write(null, new IIOImage(dst, null, null), param);
                } finally {
                    writer.dispose();
                }
                byte[] resized = out.toByteArray();
                return resized.length < original.length ? new CachedThumb(resized, "image/jpeg") : new CachedThumb(original, mime);
            }
            ImageIO.write(dst, "png", out);
            return new CachedThumb(out.toByteArray(), "image/png");
        } catch (Exception ignored) {
            return new CachedThumb(original, mime);
        }
    }

    @GetMapping("/admin/v1/bird/content/preview") public Object preview(@RequestHeader(value="X-Preview-Token",required=false) String token){return content.preview(token);}
    @GetMapping("/admin/v1/bird/content/preview/assets/{id}") public ResponseEntity<byte[]> previewAsset(@PathVariable String id,@RequestHeader(value="X-Preview-Token",required=false) String token){if(token==null)throw ContentService.failure(HttpStatus.UNAUTHORIZED,"PREVIEW_EXPIRED");byte[] bytes=content.readAsset(id,false,token);return ResponseEntity.ok().contentType(MediaType.parseMediaType((String)content.assetRow(id).get("mime"))).header("Cache-Control","no-store").body(bytes);}
}
