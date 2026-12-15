package com.azayr.inertia.vite;

import java.util.Optional;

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
