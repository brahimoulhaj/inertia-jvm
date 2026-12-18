package com.azayr.inertia.spring;

import com.azayr.inertia.Inertia;
import com.azayr.inertia.InertiaRedirect;
import com.azayr.inertia.InertiaResponse;
import com.azayr.inertia.InertiaResult;
import com.azayr.inertia.InertiaSharedProps;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.validation.Valid;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.NotBlank;
import org.springframework.boot.autoconfigure.SpringBootApplication;
import org.springframework.context.annotation.Bean;
import org.springframework.data.domain.PageRequest;
import org.springframework.data.domain.SliceImpl;
import org.springframework.security.config.annotation.web.builders.HttpSecurity;
import org.springframework.security.web.SecurityFilterChain;
import org.springframework.stereotype.Controller;
import org.springframework.validation.BindingResult;
import org.springframework.web.bind.annotation.ControllerAdvice;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.bind.annotation.RestControllerAdvice;
import org.springframework.web.servlet.resource.NoResourceFoundException;

import java.util.List;
import java.util.Map;
import java.util.NoSuchElementException;
import java.util.concurrent.Callable;

@SpringBootApplication
class TestApplication {

    record Item(@NotBlank(message = "required") String name) {
    }

    record Form(@NotBlank(message = "required") String title, @Valid List<Item> items) {
    }

    @Bean
    SecurityFilterChain security(HttpSecurity http) throws Exception {
        return http.authorizeHttpRequests(a -> a.requestMatchers("/admin").authenticated().anyRequest().permitAll())
                .formLogin(login -> login.loginPage("/login"))
                .csrf(csrf -> csrf.spa())
                .build();
    }

    @Bean
    InertiaSharedProps shared() {
        return request -> Map.of("method", request.unwrap(HttpServletRequest.class).getMethod());
    }

    @Controller
    static class Pages {

        @GetMapping("/page")
        InertiaResponse page() {
            return Inertia.render("Page", Map.of("slow", Inertia.defer(() -> 1), "n", 5L)).withViewData("title", "T");
        }

        @GetMapping("/async")
        Callable<InertiaResponse> async() {
            return () -> Inertia.render("Async");
        }

        @GetMapping("/scroll")
        InertiaResponse scroll() {
            return Inertia.render("Scroll", Map.of("posts",
                    InertiaPages.scroll(() -> new SliceImpl<>(List.of("b"), PageRequest.of(1, 1), true))));
        }

        final java.util.concurrent.atomic.AtomicInteger validSaved = new java.util.concurrent.atomic.AtomicInteger();

        @PostMapping("/valid")
        InertiaRedirect valid(@Valid @RequestBody Form form) {
            validSaved.incrementAndGet();
            return Inertia.redirect("/page").flash("toast", "saved");
        }

        @PostMapping("/manual")
        InertiaResult manual(@Valid @RequestBody Form form, BindingResult result) {
            return result.hasErrors() ? Inertia.back().errors(InertiaErrors.from(result)) : Inertia.redirect("/page");
        }

        final java.util.concurrent.atomic.AtomicInteger saved = new java.util.concurrent.atomic.AtomicInteger();

        @PostMapping("/precog")
        InertiaRedirect precog(@Valid @RequestBody Form form, Precognition precognition) {
            if (precognition.shouldValidate("title") && "taken".equals(form.title())) {
                return Inertia.back().error("title", "already taken");
            }
            precognition.finish();
            saved.incrementAndGet();
            return Inertia.redirect("/page").flash("toast", "saved");
        }

        @PostMapping("/param")
        InertiaRedirect param(@RequestParam @Min(value = 10, message = "too small") int amount) {
            return Inertia.redirect("/page");
        }

        @PutMapping("/view-name")
        String viewName() {
            return "redirect:/page";
        }

        @DeleteMapping("/missing")
        InertiaResponse missing() {
            throw new NoSuchElementException("gone");
        }
    }

    @Controller
    @EncryptHistory
    static class SecretPages {

        @GetMapping("/secret")
        InertiaResponse secret() {
            return Inertia.render("Secret");
        }

        @GetMapping("/secret/public")
        @EncryptHistory(false)
        InertiaResponse optOut() {
            return Inertia.render("Public");
        }
    }

    @RestController
    static class Api {

        @GetMapping("/rest-page")
        InertiaResponse page() {
            return Inertia.render("Rest");
        }

        @GetMapping("/rest-json")
        Map<String, String> json() {
            return Map.of("plain", "json");
        }

        @DeleteMapping("/void")
        void nothing() {
        }

        @PostMapping("/api/items")
        Map<String, String> createItem(@Valid @RequestBody Form form, Precognition precognition) {
            if ("taken".equals(form.title())) {
                precognition.fail("title", "already taken");
            }
            precognition.finish();
            return Map.of("title", form.title());
        }
    }

    @RestControllerAdvice
    static class RestErrors {

        @ExceptionHandler(NoSuchElementException.class)
        InertiaResponse notFound() {
            return Inertia.render("Error", Map.of("status", 404)).status(404);
        }
    }

    @ControllerAdvice
    static class Errors {

        @ExceptionHandler(NoResourceFoundException.class)
        InertiaResponse notFound() {
            return Inertia.render("Error", Map.of("status", 404)).status(404);
        }
    }
}
