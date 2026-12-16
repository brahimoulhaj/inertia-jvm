# Releasing

## Once

1. Create an account on [central.sonatype.com](https://central.sonatype.com) and register the namespace
   `com.azayr`. Sonatype verifies it through a DNS TXT record on `azayr.com`.
   Without access to that domain, use `io.github.<account>` and change `group` in `gradle.properties`.
2. Create a signing key with `gpg --full-generate-key` and publish it with
   `gpg --keyserver keyserver.ubuntu.com --send-keys <key id>`.
3. Add these repository secrets on GitHub:
   - `MAVEN_CENTRAL_USERNAME` and `MAVEN_CENTRAL_PASSWORD`: a user token generated on central.sonatype.com
   - `SIGNING_KEY`: output of `gpg --export-secret-keys --armor <key id>`
   - `SIGNING_KEY_PASSWORD`

## Every release

1. Push a tag such as `v0.1.0`. The release workflow tests, signs and uploads that version.
2. Review the deployment on central.sonatype.com and publish it. A published version cannot be changed or deleted.
3. Once it is public, update the version in `README.md`, in `docs/src/site.mjs` and in `LIBRARY_VERSION` in `cli/cli.js`.
4. Release the `npx` command, as below, so that it prints the new version.

## The npx command

It has its own version. Raise it in `cli/package.json`, commit, and run `npm login` and `npm publish` in `cli`. Merge
docs that mention a new option only after that, since they go live at once.

## Listing on the Inertia website

After 0.2.0, the first release with Ktor, open a pull request against [inertiajs/docs](https://github.com/inertiajs/docs)
that adds this row to the community adapters table:

```markdown
| Java, Kotlin | Spring Boot, Ktor, Any (Servlet) | [brahimoulhaj/inertia-jvm](https://github.com/brahimoulhaj/inertia-jvm) | v3 (partial) |
```

It is partial because Precognition and the DevTools protocol are not implemented.
