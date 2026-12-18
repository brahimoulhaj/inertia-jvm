package com.azayr.inertia.vite;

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
