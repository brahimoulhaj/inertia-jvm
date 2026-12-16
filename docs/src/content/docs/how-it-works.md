---
title: How it works
description: What goes over the wire on a first visit, a navigation and a partial reload.
---

Every Inertia response carries a **page object**: the name of the component, its props, the URL and the version of the
frontend assets. The adapter decides how to send it.

## First visit

The browser asks for a page as usual and gets HTML. The page object is embedded in it, and the client renders the
component from it.

```html
<script data-page="app" type="application/json">
{"component":"Users","props":{"errors":{},"users":[…]},"url":"/users","version":"…"}
</script>
<div id="app"></div>
```

## Navigation

A click on a `<Link>` sends a request with the `X-Inertia` header. The same controller runs, but this time the page
object is the whole response. The client swaps the component without a page load.

```http
GET /users HTTP/1.1
X-Inertia: true
X-Inertia-Version: 4f2a…
```

```http
HTTP/1.1 200 OK
Content-Type: application/json
Vary: X-Inertia
X-Inertia: true

{"component":"Users","props":{…},"url":"/users","version":"4f2a…"}
```

## Partial reload

A page can ask for some of its props again, with `router.reload({ only: ['stats'] })`. The request names them, and the
adapter skips the others.

```http
GET /users HTTP/1.1
X-Inertia: true
X-Inertia-Partial-Component: Users
X-Inertia-Partial-Data: stats
```

Only props wrapped in a supplier are skipped entirely. A plain value was already computed when the controller passed
it. See [Props](/props/).

## Forms

A form posts JSON. The controller answers with a redirect, and the client follows it to the next page. After a `PUT`,
`PATCH` or `DELETE` the adapter makes that redirect a `303`, so that the browser follows it with a `GET`.

Errors and flash data wait in the session until the redirect's target is rendered.

## New versions

The version is the hash of Vite's build manifest. When you deploy a new frontend, the next navigation of an open tab
names the old version. The adapter answers `409 Conflict`, and the client loads the page in full, with the new assets.
