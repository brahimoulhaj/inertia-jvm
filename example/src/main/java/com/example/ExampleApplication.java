package com.example;

import com.azayr.inertia.Inertia;
import com.azayr.inertia.InertiaLocation;
import com.azayr.inertia.InertiaRedirect;
import com.azayr.inertia.InertiaResponse;
import com.azayr.inertia.InertiaSharedProps;
import com.azayr.inertia.ScrollPage;
import jakarta.validation.Valid;
import jakarta.validation.constraints.Email;
import jakarta.validation.constraints.NotBlank;
import org.springframework.boot.SpringApplication;
import org.springframework.boot.autoconfigure.SpringBootApplication;
import org.springframework.context.annotation.Bean;
import org.springframework.stereotype.Controller;
import org.springframework.web.bind.annotation.ControllerAdvice;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.servlet.resource.NoResourceFoundException;

import java.time.LocalTime;
import java.util.List;
import java.util.Map;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.stream.IntStream;

@SpringBootApplication
public class ExampleApplication {

    public static void main(String[] args) {
        SpringApplication.run(ExampleApplication.class, args);
    }

    @Bean
    InertiaSharedProps sharedProps() {
        return request -> Map.of("app", Map.of("name", "Inertia Spring Boot"));
    }
}

@Controller
class UserController {

    private static final int PAGE_SIZE = 20;

    record User(int id, String name, String email) {
    }

    record UserForm(@NotBlank String name, @NotBlank @Email String email) {
    }

    private final AtomicInteger ids = new AtomicInteger(60);
    private final List<User> users = new CopyOnWriteArrayList<>(IntStream.rangeClosed(1, 60)
            .mapToObj(i -> new User(i, "User " + i, "user" + i + "@example.com")).toList());

    @GetMapping("/")
    InertiaResponse home() {
        return Inertia.render("Home", Map.of(
                "time", Inertia.lazy(() -> LocalTime.now().toString()),
                "rendered", Inertia.lazy(() -> LocalTime.now().toString()),
                "stats", Inertia.defer(() -> Map.of("users", users.size())),
                "report", Inertia.defer(UserController::brokenReport, "report").rescue()));
    }

    private static String brokenReport() {
        throw new IllegalStateException("The report service is down (on purpose)");
    }

    @GetMapping("/users")
    InertiaResponse index(@RequestParam(defaultValue = "1") int page) {
        return Inertia.render("Users", Map.of("users", Inertia.scroll(() -> {
            List<User> items = users.stream().skip((page - 1L) * PAGE_SIZE).limit(PAGE_SIZE).toList();
            return ScrollPage.of(items, page, page * PAGE_SIZE < users.size());
        })));
    }

    @GetMapping("/users/new")
    InertiaResponse create() {
        return Inertia.render("CreateUser");
    }

    @PostMapping("/users")
    InertiaRedirect store(@Valid @RequestBody UserForm form) {
        users.add(0, new User(ids.incrementAndGet(), form.name(), form.email()));
        return Inertia.redirect("/users").flash("message", form.name() + " was created");
    }

    @DeleteMapping("/users/{id}")
    InertiaRedirect delete(@PathVariable int id) {
        users.removeIf(user -> user.id() == id);
        return Inertia.back().flash("message", "User " + id + " was deleted");
    }

    @GetMapping("/docs")
    InertiaLocation docs() {
        return Inertia.location("https://inertiajs.com");
    }
}

@ControllerAdvice
class ErrorPages {

    @ExceptionHandler(NoResourceFoundException.class)
    InertiaResponse notFound() {
        return Inertia.render("Error", Map.of("status", 404)).status(404);
    }
}
