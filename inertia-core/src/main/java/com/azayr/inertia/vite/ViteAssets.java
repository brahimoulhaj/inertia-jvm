package com.azayr.inertia.vite;

import com.azayr.inertia.JsonCodec;

import java.io.IOException;
import java.io.InputStream;
import java.io.UncheckedIOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.NoSuchFileException;
import java.nio.file.Path;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.HexFormat;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.Set;

/**
 * Loads assets from the Vite dev server while it runs, and from the build manifest otherwise.
 *
 * <p>The dev server announces itself through a hot file that holds its URL. The file is read on
 * every request, so Vite may start, stop or change port without restarting the application.
 */
public final class ViteAssets implements AssetProvider {

    /** Opens a resource. */
    @FunctionalInterface
    public interface ManifestSource {

        /** The manifest, or {@code null} when the frontend has not been built. */
        InputStream open() throws IOException;
    }

    private record Manifest(String version, Map<?, ?> chunks) {
    }

    private final JsonCodec json;
    private final Path hotFile;
    private final String entry;
    private final ManifestSource source;
    private final String assetUrl;
    private final boolean reactRefresh;
    private volatile Manifest manifest;

    /**
     * @param hotFile      file that holds the dev server's URL while it runs
     * @param entry        entry module, relative to the Vite root, as it appears in the manifest
     * @param source       Vite's {@code manifest.json}
     * @param assetUrl     base URL of the built assets, or {@code null} for the context path
     * @param reactRefresh whether to set up React Fast Refresh, or {@code null} to enable it for
     *                     {@code .jsx} and {@code .tsx} entries
     */
    public ViteAssets(JsonCodec json, Path hotFile, String entry, ManifestSource source,
                      String assetUrl, Boolean reactRefresh) {
        this.json = Objects.requireNonNull(json);
        this.hotFile = Objects.requireNonNull(hotFile);
        this.entry = Objects.requireNonNull(entry);
        this.source = Objects.requireNonNull(source);
        this.assetUrl = assetUrl;
        this.reactRefresh = reactRefresh != null ? reactRefresh : entry.endsWith(".tsx") || entry.endsWith(".jsx");
    }

    @Override
    public Optional<String> devServerUrl() {
        try {
            String url = Files.readString(hotFile).trim();
            return url.isEmpty() ? Optional.empty() : Optional.of(stripSlash(url));
        } catch (NoSuchFileException e) {
            return Optional.empty();
        } catch (IOException e) {
            throw new UncheckedIOException("Cannot read the Vite hot file " + hotFile, e);
        }
    }

    @Override
    public String version() {
        if (devServerUrl().isPresent()) {
            return "dev";
        }
        Manifest current = manifest();
        return current == null ? "" : current.version();
    }

    @Override
    public String tags(String contextPath) {
        return devServerUrl().map(this::devTags).orElseGet(() -> buildTags(contextPath));
    }

    @Override
    public Optional<Boolean> hasComponent(String component, List<String> extensions) {
        Manifest current = manifest();
        if (current == null) {
            return Optional.empty();
        }
        for (String ext : extensions) {
            String suffix = ext.startsWith(".") ? ext : "." + ext;
            String target = component + suffix;
            for (Object rawKey : current.chunks().keySet()) {
                String key = String.valueOf(rawKey);
                if (key.equals(target) || key.endsWith("/" + target)) {
                    return Optional.of(true);
                }
            }
        }
        return Optional.of(false);
    }

    private String devTags(String url) {
        String base = escape(url);
        StringBuilder tags = new StringBuilder();
        if (reactRefresh) {
            tags.append("""
                    <script type="module">
                      import RefreshRuntime from '%s/@react-refresh'
                      RefreshRuntime.injectIntoGlobalHook(window)
                      window.$RefreshReg$ = () => {}
                      window.$RefreshSig$ = () => (type) => type
                      window.__vite_plugin_react_preamble_installed__ = true
                    </script>
                    """.formatted(base));
        }
        return tags.append(script(base + "/@vite/client"))
                .append(script(base + "/" + escape(entry)))
                .toString();
    }

    private String buildTags(String contextPath) {
        Manifest current = manifest();
        if (current == null) {
            throw new IllegalStateException("No Vite dev server is running (no hot file at "
                    + hotFile.toAbsolutePath() + ") and no Vite manifest was found. "
                    + "Start the dev server or build the frontend with build.manifest enabled.");
        }
        if (!(current.chunks().get(entry) instanceof Map<?, ?> chunk)) {
            throw new IllegalStateException("The Vite manifest has no entry '" + entry
                    + "'. Available: " + current.chunks().keySet());
        }
        Set<String> styles = new LinkedHashSet<>();
        Set<String> preloads = new LinkedHashSet<>();
        collect(current.chunks(), entry, styles, preloads, new LinkedHashSet<>());

        String base = stripSlash(assetUrl != null ? assetUrl : contextPath) + "/";
        StringBuilder tags = new StringBuilder();
        styles.forEach(file -> tags.append("<link rel=\"stylesheet\" href=\"")
                .append(escape(base + file)).append("\">\n"));
        preloads.forEach(file -> tags.append("<link rel=\"modulepreload\" href=\"")
                .append(escape(base + file)).append("\">\n"));
        return tags.append(script(escape(base + chunk.get("file")))).toString();
    }

    /** Gathers the styles and files of a chunk's static imports, dependencies first. */
    private static void collect(Map<?, ?> chunks, Object name, Set<String> styles, Set<String> preloads,
                                Set<Object> visited) {
        if (!visited.add(name) || !(chunks.get(name) instanceof Map<?, ?> chunk)) {
            return;
        }
        if (chunk.get("imports") instanceof List<?> imports) {
            for (Object imported : imports) {
                collect(chunks, imported, styles, preloads, visited);
                if (chunks.get(imported) instanceof Map<?, ?> target) {
                    preloads.add(String.valueOf(target.get("file")));
                }
            }
        }
        if (chunk.get("css") instanceof List<?> css) {
            css.forEach(file -> styles.add(String.valueOf(file)));
        }
    }

    /** Built assets do not change while the application runs, so the manifest is read once. */
    private Manifest manifest() {
        Manifest current = manifest;
        if (current == null) {
            try (InputStream in = source.open()) {
                if (in == null) {
                    return null;
                }
                byte[] bytes = in.readAllBytes();
                String hash = HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256").digest(bytes));
                current = new Manifest(hash.substring(0, 32),
                        (Map<?, ?>) json.read(new String(bytes, StandardCharsets.UTF_8)));
                manifest = current;
            } catch (IOException e) {
                throw new UncheckedIOException("Cannot read the Vite manifest", e);
            } catch (NoSuchAlgorithmException e) {
                throw new IllegalStateException(e);
            }
        }
        return current;
    }

    private static String script(String escapedUrl) {
        return "<script type=\"module\" src=\"" + escapedUrl + "\"></script>\n";
    }

    private static String stripSlash(String url) {
        return url.endsWith("/") ? url.substring(0, url.length() - 1) : url;
    }

    private static String escape(String value) {
        return value.replace("&", "&amp;").replace("\"", "&quot;").replace("<", "&lt;").replace("'", "&#39;");
    }
}
