package com.azayr.inertia.vite;

import java.util.List;
import java.util.Objects;
import java.util.Optional;
import java.util.function.Supplier;

/** Supplies the frontend's script and style tags, and the version that identifies them. */
public interface AssetProvider {

    /** Changes whenever the built assets change. Empty when versions are not tracked. */
    String version();

    /** HTML that loads the frontend, for the document head. */
    String tags(String contextPath);

    /** Base URL of the running Vite dev server, if any. */
    default Optional<String> devServerUrl() {
        return Optional.empty();
    }

    /**
     * Whether the built asset manifest contains a chunk for {@code component} (with one of
     * {@code extensions}), or empty when no manifest is available.
     */
    default Optional<Boolean> hasComponent(String component, List<String> extensions) {
        return Optional.empty();
    }

    /** Returns an {@link AssetProvider} that delegates tags and dev server URL, with a custom version. */
    default AssetProvider withVersion(Supplier<String> version) {
        Objects.requireNonNull(version, "version");
        AssetProvider self = this;
        return new AssetProvider() {
            @Override
            public String version() {
                return Objects.requireNonNullElse(version.get(), "");
            }

            @Override
            public String tags(String contextPath) {
                return self.tags(contextPath);
            }

            @Override
            public Optional<String> devServerUrl() {
                return self.devServerUrl();
            }

            @Override
            public Optional<Boolean> hasComponent(String component, List<String> extensions) {
                return self.hasComponent(component, extensions);
            }
        };
    }

    /** No tags and no version, for templates that load the frontend themselves. */
    static AssetProvider none() {
        return new AssetProvider() {
            @Override
            public String version() {
                return "";
            }

            @Override
            public String tags(String contextPath) {
                return "";
            }
        };
    }
}
