---
name: inertia-jvm-forms
description: Forms and other writes in an inertia-jvm (com.azayr.inertia) application with Spring Boot or Ktor. Use when adding a form, validation, a delete or update action, a flash message or a file upload, and when form errors do not show up.
---

# Forms with inertia-jvm

A write ends in a redirect. The client follows it, and the next page shows the result or, after `back()`, the form with
its errors. Errors and flash data wait in the session for that next page.

## Add a form

1. Write the handler. It returns a redirect on every path.

   Spring Boot sends the user back with the errors of `@Valid` by itself, and the method body does not run:

   ```java
   @PostMapping("/users")
   InertiaRedirect store(@Valid @RequestBody UserForm form) {
       if (users.exists(form.email())) {
           return Inertia.back().error("email", "Already taken");
       }
       users.create(form);
       return Inertia.redirect("/users").flash("message", "User created");
   }
   ```

   Ktor has no automatic errors. Collect them as a map of field to message:

   ```kotlin
   post("/users") {
       val form = call.receive<UserForm>()
       val errors = form.errors()
       if (errors.isNotEmpty()) {
           return@post call.respond(Inertia.back().errors(errors))
       }
       users.create(form)
       call.respond(Inertia.redirect("/users").flash("message", "User created"))
   }
   ```

2. Write the component with `useForm`. Its field names match the form class. Show `form.errors.<field>` next to each
   field, and disable the button while `form.processing`.
3. Show flash data in the layout, from `usePage().flash`. It is not a prop.
4. Try both outcomes. Done when invalid input shows a message next to each invalid field and keeps what was typed, and
   valid input lands on the next page with its message.

For an update or delete, call `form.put`, `form.patch` or `router.delete`. The redirect is the same.

## Live validation (Precognition) and `useHttp`

- **Precognition**: In Spring Boot, `@Valid` controllers handle Precognition (`useForm('post', '/users', …)` +
  `form.validate('email')`) automatically—invalid fields return filtered `422` JSON, and valid requests short-circuit
  with `204` before the method body runs. Only inject `BindingResult` + `Precognition` (`shouldValidate`, `finish`) when
  adding custom controller checks outside `@Valid`.
- **`useHttp`**: Non-Inertia requests with `Accept: application/json` automatically receive `422` JSON
  `{ message, errors }` on validation failures.
- **Ktor `RequestValidation`**: Install Ktor's `RequestValidation` and return `"field: message"` reasons; `InertiaPlugin`
  converts them automatically for Inertia visits, `useHttp`, and Precognition.

## When it does not work

| Symptom | Cause |
| :--- | :--- |
| `415`, or all fields are `null` in Spring | JSON needs `@RequestBody`. A form with files is multipart and needs `@ModelAttribute`. |
| `@Valid` has no effect | `spring-boot-starter-validation` is missing |
| `400` page instead of errors | Another `@ExceptionHandler` takes the exception, often through `spring.mvc.problemdetails.enabled` |
| Errors or flash data never arrive in Ktor | `install(Sessions) { inertia() }` is missing |
| `403` on every post with Spring Security | CSRF: use `http.csrf(csrf -> csrf.spa())` |
| Nested field has no message | The key uses dots: `items.0.name` |

## Details

- Error bags, several messages per field, `BindingResult`: https://brahimoulhaj.github.io/inertia-jvm/validation.md
- CSRF and clearing page data on logout: https://brahimoulhaj.github.io/inertia-jvm/security.md
