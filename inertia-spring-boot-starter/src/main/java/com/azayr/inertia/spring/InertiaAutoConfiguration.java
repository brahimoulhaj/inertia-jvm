package com.azayr.inertia.spring;

import com.azayr.inertia.InertiaEngine;
import com.azayr.inertia.InertiaSharedProps;
import com.azayr.inertia.JsonCodec;
import com.azayr.inertia.jackson.JacksonCodec;
import com.azayr.inertia.servlet.InertiaFilter;
import com.azayr.inertia.ssr.HttpSsrGateway;
import com.azayr.inertia.ssr.SsrGateway;
import com.azayr.inertia.view.HtmlTemplate;
import com.azayr.inertia.view.RootView;
import com.azayr.inertia.vite.AssetProvider;
import com.azayr.inertia.vite.ViteAssets;
import jakarta.servlet.DispatcherType;
import jakarta.servlet.http.HttpServletRequest;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.boot.autoconfigure.AutoConfiguration;
import org.springframework.boot.autoconfigure.condition.ConditionalOnClass;
import org.springframework.boot.autoconfigure.condition.ConditionalOnMissingBean;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.boot.autoconfigure.condition.ConditionalOnWebApplication;
import org.springframework.boot.context.properties.EnableConfigurationProperties;
import org.springframework.boot.jackson.autoconfigure.JacksonAutoConfiguration;
import org.springframework.boot.web.servlet.FilterRegistrationBean;
import org.springframework.context.MessageSource;
import org.springframework.context.annotation.Bean;
import org.springframework.http.server.PathContainer;
import org.springframework.web.servlet.DispatcherServlet;
import org.springframework.web.util.pattern.PathPattern;
import org.springframework.web.util.pattern.PathPatternParser;
import tools.jackson.databind.json.JsonMapper;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.util.List;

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
    SsrGateway inertiaSsrGateway(JsonCodec json, AssetProvider assets, InertiaProperties properties) {
        InertiaProperties.Ssr ssr = properties.ssr();
        if (!ssr.enabled()) {
            return SsrGateway.disabled();
        }
        List<PathPattern> except = ssr.except().stream().map(PathPatternParser.defaultInstance::parse).toList();
        return new HttpSsrGateway(json, assets, ssr.url(), ssr.timeout(), ssr.throwOnError())
                .except(request -> {
                    HttpServletRequest servletRequest = request.unwrap(HttpServletRequest.class);
                    PathContainer path = PathContainer.parsePath(servletRequest.getRequestURI()
                            .substring(servletRequest.getContextPath().length()));
                    return except.stream().anyMatch(pattern -> pattern.matches(path));
                });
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
    InertiaEngine inertiaEngine(JsonCodec json, RootView rootView, AssetProvider assets, SsrGateway ssr,
                                ObjectProvider<InertiaSharedProps> sharedProps, InertiaProperties properties) {
        InertiaEngine.Builder builder = InertiaEngine.builder(json, rootView)
                .assets(assets)
                .ssr(ssr)
                .encryptHistory(properties.encryptHistory())
                .preserveBigIntegers(properties.preserveBigIntegers())
                .allErrors(properties.allErrors());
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
}
