package com.azayr.inertia.spring;

import com.azayr.inertia.InertiaEngine;
import com.azayr.inertia.InertiaSharedProps;
import com.azayr.inertia.JsonCodec;
import com.azayr.inertia.devtools.InertiaDevTools;
import com.azayr.inertia.jackson.JacksonCodec;
import com.azayr.inertia.servlet.InertiaFilter;
import com.azayr.inertia.ssr.HttpSsrGateway;
import com.azayr.inertia.ssr.SsrGateway;
import com.azayr.inertia.ssr.SsrMarkup;
import com.azayr.inertia.ssr.graaljs.GraalSsrGateway;
import com.azayr.inertia.view.HtmlTemplate;
import com.azayr.inertia.view.RootView;
import com.azayr.inertia.vite.AssetProvider;
import com.azayr.inertia.vite.ViteAssets;
import jakarta.servlet.DispatcherType;
import jakarta.servlet.http.HttpServletRequest;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.boot.autoconfigure.AutoConfiguration;
import org.springframework.boot.autoconfigure.condition.ConditionalOnClass;
import org.springframework.boot.autoconfigure.condition.ConditionalOnExpression;
import org.springframework.boot.autoconfigure.condition.ConditionalOnMissingBean;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.boot.autoconfigure.condition.ConditionalOnWebApplication;
import org.springframework.boot.context.properties.EnableConfigurationProperties;
import org.springframework.boot.health.autoconfigure.contributor.ConditionalOnEnabledHealthIndicator;
import org.springframework.boot.health.contributor.Health;
import org.springframework.boot.health.contributor.HealthIndicator;
import org.springframework.boot.jackson.autoconfigure.JacksonAutoConfiguration;
import org.springframework.boot.web.servlet.FilterRegistrationBean;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.context.MessageSource;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.http.server.PathContainer;
import org.springframework.web.servlet.DispatcherServlet;
import org.springframework.web.util.pattern.PathPattern;
import org.springframework.web.util.pattern.PathPatternParser;
import tools.jackson.databind.json.JsonMapper;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.util.List;
import java.util.Optional;

/** Sets up Inertia for Spring MVC. Declare a bean of the same type to replace any part. */
@AutoConfiguration(after = JacksonAutoConfiguration.class)
@ConditionalOnWebApplication(type = ConditionalOnWebApplication.Type.SERVLET)
@ConditionalOnClass(DispatcherServlet.class)
@EnableConfigurationProperties(InertiaProperties.class)
public class InertiaAutoConfiguration {

    /**
     * Runs before Spring Security's filter chain (-100), whose redirects must be adapted, and after
     * the filters for forwarded headers and Spring Session.
     */
    static final int FILTER_ORDER = -110;

    @Bean
    @ConditionalOnMissingBean
    JsonCodec inertiaJsonCodec(JsonMapper mapper) {
        return new JacksonCodec(mapper);
    }

    @Bean
    @ConditionalOnMissingBean
    AssetProvider inertiaAssetProvider(JsonCodec json, InertiaProperties properties) {
        InertiaProperties.Vite vite = properties.vite();
        if (!vite.enabled()) {
            return AssetProvider.none();
        }
        return new ViteAssets(json, vite.hotFile(), vite.entry(),
                () -> vite.manifest().exists() ? vite.manifest().getInputStream() : null,
                vite.assetUrl(), vite.reactRefresh());
    }

    @Bean
    @ConditionalOnMissingBean
    @ConditionalOnProperty(prefix = "inertia.ssr.graal", name = "enabled", havingValue = "false", matchIfMissing = true)
    SsrGateway inertiaSsrGateway(JsonCodec json, AssetProvider assets, InertiaProperties properties,
                                 ApplicationEventPublisher events) {
        InertiaProperties.Ssr ssr = properties.ssr();
        if (!ssr.enabled()) {
            return SsrGateway.disabled();
        }
        return withExcept(httpSsrGateway(json, assets, ssr, events), ssr.except());
    }

    static HttpSsrGateway httpSsrGateway(JsonCodec json, AssetProvider assets, InertiaProperties.Ssr ssr,
                                         ApplicationEventPublisher events) {
        return HttpSsrGateway.builder(json, assets)
                .url(ssr.url())
                .healthUrl(ssr.healthUrl())
                .timeout(ssr.timeout())
                .throwOnError(ssr.throwOnError())
                .headers(ssr.headers())
                .retries(ssr.retries())
                .retryDelay(ssr.retryDelay())
                .onError((request, error) -> events.publishEvent(new InertiaSsrFailureEvent(request, error)))
                .build();
    }

    static SsrGateway withExcept(SsrGateway delegate, List<String> patterns) {
        if (patterns.isEmpty()) {
            return delegate;
        }
        List<PathPattern> except = patterns.stream().map(PathPatternParser.defaultInstance::parse).toList();
        return delegate.except(request -> matchesAny(request, except));
    }

    private static boolean matchesAny(com.azayr.inertia.InertiaRequest request, List<PathPattern> patterns) {
        HttpServletRequest servletRequest = request.unwrap(HttpServletRequest.class);
        if (servletRequest == null) {
            return false;
        }
        PathContainer path = PathContainer.parsePath(servletRequest.getRequestURI()
                .substring(servletRequest.getContextPath().length()));
        return patterns.stream().anyMatch(pattern -> pattern.matches(path));
    }

    @Bean
    @ConditionalOnMissingBean
    RootView inertiaRootView(InertiaProperties properties) throws IOException {
        if (!properties.rootTemplate().exists()) {
            throw new IllegalStateException("The Inertia root template " + properties.rootTemplate().getDescription()
                    + " does not exist. Create it or set inertia.root-template.");
        }
        return new HtmlTemplate(properties.rootTemplate().getContentAsString(StandardCharsets.UTF_8));
    }

    @Bean
    @ConditionalOnMissingBean
    @ConditionalOnProperty(prefix = "inertia.live.sse", name = "enabled", havingValue = "true")
    InertiaSseBroker inertiaSseBroker(InertiaProperties properties) {
        return new InertiaSseBroker(properties.live().sse().timeout());
    }

    @Bean
    @ConditionalOnMissingBean
    @ConditionalOnProperty(prefix = "inertia.live.sse", name = "enabled", havingValue = "true")
    InertiaSseController inertiaSseController(InertiaSseBroker broker) {
        return new InertiaSseController(broker);
    }

    @Bean
    @ConditionalOnMissingBean
    @ConditionalOnProperty(prefix = "inertia.devtools", name = "enabled", havingValue = "true")
    InertiaDevTools inertiaDevTools(InertiaProperties properties) {
        InertiaProperties.Devtools devtools = properties.devtools();
        return new InertiaDevTools(devtools.maxEntriesPerTab(), devtools.ttl());
    }

    @Bean
    @ConditionalOnMissingBean
    InertiaEngine inertiaEngine(JsonCodec json, RootView rootView, AssetProvider assets, SsrGateway ssr,
                                ObjectProvider<InertiaSharedProps> sharedProps,
                                ObjectProvider<InertiaDevTools> devtools,
                                InertiaProperties properties) {
        InertiaEngine.Builder builder = InertiaEngine.builder(json, rootView)
                .assets(assets)
                .ssr(ssr)
                .devtools(devtools.getIfAvailable())
                .rootId(properties.rootId())
                .fallbackHead(properties.ssr().fallbackHead())
                .preserveBigIntegers(properties.preserveBigIntegers())
                .allErrors(properties.allErrors())
                .exposeSharedPropKeys(properties.exposeSharedPropKeys());
        if (properties.encryptHistory()) {
            builder.encryptHistory(true);
        } else if (!properties.encryptHistoryPaths().isEmpty()) {
            List<PathPattern> encrypted = properties.encryptHistoryPaths().stream()
                    .map(PathPatternParser.defaultInstance::parse).toList();
            builder.encryptHistory(request -> matchesAny(request, encrypted));
        }
        if (properties.pages().ensureExist()) {
            builder.ensurePagesExist(properties.pages().paths(), properties.pages().extensions());
        }
        sharedProps.orderedStream().forEach(builder::share);
        return builder.build();
    }

    @Bean
    @ConditionalOnMissingBean(name = "inertiaFilter")
    FilterRegistrationBean<InertiaFilter> inertiaFilter(InertiaEngine engine) {
        FilterRegistrationBean<InertiaFilter> registration = new FilterRegistrationBean<>(new InertiaFilter(engine));
        registration.setDispatcherTypes(DispatcherType.REQUEST, DispatcherType.ASYNC);
        registration.setOrder(FILTER_ORDER);
        return registration;
    }

    @Bean
    InertiaWebMvcConfigurer inertiaWebMvcConfigurer(InertiaEngine engine, MessageSource messages) {
        return new InertiaWebMvcConfigurer(engine, messages);
    }

    @Bean
    static InertiaHandlerPrioritizer inertiaHandlerPrioritizer() {
        return new InertiaHandlerPrioritizer();
    }

    @Bean
    @ConditionalOnMissingBean
    @ConditionalOnProperty("inertia.ssr.process.enabled")
    InertiaSsrProcess inertiaSsrProcess(InertiaProperties properties) {
        return new InertiaSsrProcess(properties.ssr().process());
    }

    @Configuration(proxyBeanMethods = false)
    @ConditionalOnClass(GraalSsrGateway.class)
    @ConditionalOnProperty(prefix = "inertia.ssr.graal", name = "enabled", havingValue = "true")
    static class GraalSsrConfiguration {

        @Bean
        @ConditionalOnMissingBean(SsrGateway.class)
        SsrGateway inertiaGraalSsrGateway(JsonCodec json, AssetProvider assets, InertiaProperties properties,
                                          ApplicationEventPublisher events) throws IOException {
            InertiaProperties.Ssr ssr = properties.ssr();
            InertiaProperties.Graal graal = ssr.graal();
            if (!graal.bundle().exists()) {
                throw new IllegalStateException("The GraalJS SSR bundle " + graal.bundle().getDescription()
                        + " does not exist. Build it or set inertia.ssr.graal.bundle.");
            }
            GraalSsrGateway graalGateway = GraalSsrGateway.builder(json)
                    .bundleSource(graal.bundle().getContentAsString(StandardCharsets.UTF_8))
                    .poolSize(graal.poolSize())
                    .throwOnError(ssr.throwOnError())
                    .onError((request, error) -> events.publishEvent(new InertiaSsrFailureEvent(request, error)))
                    .build();
            HttpSsrGateway devGateway = httpSsrGateway(json, assets, ssr, events);
            SsrGateway routed = withExcept(
                    new SsrGateway() {
                        @Override
                        public Optional<SsrMarkup> render(com.azayr.inertia.InertiaRequest request, String pageJson) {
                            return assets.devServerUrl().isPresent()
                                    ? devGateway.render(request, pageJson)
                                    : graalGateway.render(request, pageJson);
                        }

                        @Override
                        public boolean isHealthy() {
                            return assets.devServerUrl().isPresent() ? devGateway.isHealthy() : graalGateway.isHealthy();
                        }

                        @Override
                        public java.util.Map<String, Object> healthDetails() {
                            return assets.devServerUrl().isPresent() ? devGateway.healthDetails() : graalGateway.healthDetails();
                        }
                    },
                    ssr.except());
            return new ManagedSsrGateway(routed, graalGateway::close);
        }
    }

    @Configuration(proxyBeanMethods = false)
    @ConditionalOnClass({HealthIndicator.class, ConditionalOnEnabledHealthIndicator.class})
    @ConditionalOnEnabledHealthIndicator("inertiaSsr")
    @ConditionalOnExpression("${inertia.ssr.enabled:false} or ${inertia.ssr.graal.enabled:false}")
    static class SsrHealthConfiguration {

        @Bean
        @ConditionalOnMissingBean(name = "inertiaSsrHealthIndicator")
        HealthIndicator inertiaSsrHealthIndicator(SsrGateway ssr) {
            return () -> {
                Health.Builder builder = ssr.isHealthy() ? Health.up() : Health.down();
                return builder.withDetails(ssr.healthDetails()).build();
            };
        }
    }

    private static final class ManagedSsrGateway implements SsrGateway, AutoCloseable {

        private final SsrGateway delegate;
        private final Runnable onClose;

        ManagedSsrGateway(SsrGateway delegate, Runnable onClose) {
            this.delegate = delegate;
            this.onClose = onClose;
        }

        @Override
        public Optional<SsrMarkup> render(com.azayr.inertia.InertiaRequest request, String pageJson) {
            return delegate.render(request, pageJson);
        }

        @Override
        public boolean isHealthy() {
            return delegate.isHealthy();
        }

        @Override
        public java.util.Map<String, Object> healthDetails() {
            return delegate.healthDetails();
        }

        @Override
        public void close() {
            onClose.run();
        }
    }
}
