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

1. Set the version in `cli/package.json` and commit it.
2. Push a tag such as `v0.1.0`. The release workflow tests, signs and uploads that version.
3. Review the deployment on central.sonatype.com and publish it. A published version cannot be changed or deleted.
4. Publish the `npx` command, which prints that version: `cd cli && npm login && npm publish`.
5. Once both are public, update the version in `README.md` and in `docs/src/site.mjs`.

## Listing on the Inertia website

After 0.2.0, the first release with Ktor, open a pull request against [inertiajs/docs](https://github.com/inertiajs/docs)
that adds this row to the community adapters table:

```markdown
| Java, Kotlin | Spring Boot, Ktor, Any (Servlet) | [brahimoulhaj/inertia-jvm](https://github.com/brahimoulhaj/inertia-jvm) | v3 (partial) |
```

It is partial because Precognition and the DevTools protocol are not implemented.
