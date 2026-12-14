# CLAUDE.md

This file provides guidance to Claude Code (claude.ai/code) when working with code in this repository.

## What this repository is

`emf.util` — "Utilities and commons for Fennec EMF OSGi", part of the
[Eclipse Fennec](https://projects.eclipse.org/projects/technology.fennec) project (EPL-2.0).

It is a **home for several small, independent utility libraries** around EMF, built as a
**bnd/OSGi + Gradle hybrid workspace** (scaffolded from the `fennec-gradle` template).
Design principle: every utility has a **plain-Java core usable without OSGi** (well
unit-tested), plus an **optional OSGi layer** (a `Resource.Factory`, DS components) for
the [Fennec EMF OSGi](https://github.com/eclipse-fennec/emf.osgi) runtime.

**Bundle naming.** Each utility lives in one or more sub-projects (a directory with a
`bnd.bnd`), named `org.eclipse.fennec.<name>` (core; plain-JUnit tests live in its `test/`
folder), `.<name>.osgi` (OSGi services), `.<name>.osgi.tests` (OSGi integration tests). The
first utility is **EMF ⇄ Protobuf** — bundles `org.eclipse.fennec.protobuf` (core) and
`org.eclipse.fennec.protobuf.osgi` (see below).

## Build & test

Requires **Java 21** (CI also builds on 25). bnd toolchain on the **7.4.0 snapshot**
(`gradle.properties`, from the bndtools snapshot repo) — the released 7.3.0 has a `-pom`
snapshot regression that breaks bundle jars; move to 7.4.0 proper once released. Always
use the Gradle wrapper.

```bash
./gradlew clean build            # compile + unit tests + coverage checks
./gradlew build testOSGi         # full build incl. OSGi integration tests (bnd launcher)
./gradlew perfTest               # @Tag("perf") tests only (excluded from `build`)
./gradlew :<bundle>:test --tests '*ClassName*'   # single test class/method
./gradlew codeCoverageReport     # aggregate JaCoCo across all bundles (xml + html)
```

- Unit tests: JUnit 5 + Mockito + AssertJ. OSGi tests run in a real framework via the
  bnd launcher (`*.bndrun`).
- **`coverageFloorBundles`** in `build.gradle` is a 30%-instruction JaCoCo tripwire wired
  into `check` (currently `org.eclipse.fennec.protobuf`); add each utility's core bundle as
  it gains plain-JUnit tests.
- License headers (EPL-2.0) are enforced in CI (`apache/skywalking-eyes`, config
  `.licenserc.yaml`). Many file types are exempt (see `paths-ignore`, incl.
  `**/src-gen/**`, `**/generated/**`, `cnf/**`).

## Documentation site

VitePress site in `docs-site/`, published to `https://eclipse-fennec.github.io/emf.util/<branch>/`.

- **Source of truth is `docs/`** (hand-written markdown). `docs-site/sync-guides.mjs`
  copies an **allowlist** (`docs-site/guides.mjs`: `GUIDES` → user manual, `EXAMPLES` →
  examples) into `docs-site/docs/{guides,examples}/` before each build; links to
  non-published docs are rewritten to GitHub blob URLs. The generated dirs are git-ignored.
- Build: `cd docs-site && npm ci && npm run docs:build` (or `docs:dev` for live preview).
  Not wired into Gradle. `docs-site` is in `bnd_exclude` so bnd does not treat it as a bundle.
- Deployed by `.github/workflows/docs.yml` on push to `snapshot`/`main` (paths-filtered).

## Architecture & conventions

- **Two build systems, one workspace.** Gradle (`build.gradle`, `settings.gradle`) and bnd
  (`cnf/`) operate over the same tree. `cnf/ext/fennec.bnd` is the additive bnd config.
- **Project coordinates are single-source in `gradle.properties`** (`github_org`,
  `github_repository`, `maven_group_id=org.eclipse.fennec.util`). bnd imports the same file
  via `-include`. Never hardcode these.
- **Runtime/OSGi dependencies come from Maven Central via bnd**, listed in
  `cnf/ext/central.mvn` — NOT Gradle. Gradle `dependencies` are test-only (auto-applied to
  every subproject). Fennec libraries are enabled through `-library:` in `fennec.bnd`.
  `protobuf-java` is not yet in `central.mvn` — add it when building the Protobuf utility.
- **New bundle = new sub-project directory** with a `bnd.bnd`; the bnd workspace plugin
  sweeps it into the graph. Root Gradle applies `java` + `jacoco` to every subproject.
- **`org.eclipse.fennec.util.workspace.library`** is a `-resourceonly` bnd *library*
  (`bnd.library=fennecUtil`) that publishes the emf.util bundles + their Maven dependency
  closure. Downstream Fennec workspaces consume everything here by adding the artifact to
  their `central.mvn` and enabling `-library: fennecUtil`. When a bundle is added/changed,
  re-resolve its closure: `./gradlew :org.eclipse.fennec.util.workspace.library:resolve.required`
  (updates `required.bndrun`), which feeds the generated `fennecUtil.maven` index.
- **Generated code** (`src-gen*`, `generated/`) is not hand-edited. For EMF
  `.ecore`/`.genmodel` work, ask the user rather than hand-writing model code.
- **Eclipse import.** Projects are imported into bndtools as a bnd workspace; bnd/Gradle
  generate the `.project`/`.classpath` on sync.

## Branch flow, releases & CI hardening

- **Flow:** PRs merge into **`snapshot`** (snapshot artifacts published from there);
  releases are cut from the protected **`main`** branch. Releases publish to Maven Central
  (Sonatype), driven by GitHub Actions (`-releaserepo` is intentionally not overridden).
- **Workflows** (`.github/workflows/`). `snapshot` (push to `snapshot`) and `release`
  (push to `main`) are **orchestrators** with gated jobs — `license → build (+testOSGi
  +publish) → docs → deploy` via `needs:` — so a failed license check or build stops the
  publish AND the docs deploy. `build` runs on PRs + feature branches; `license` runs on
  PRs + feature branches (the orchestrators run it as their first job on `main`/`snapshot`
  to avoid a duplicate); `docs` is `workflow_dispatch`-only (the auto docs build/deploy is a
  job in the orchestrators); plus `scorecard` (OpenSSF), `dependency-review` and `sbom`.
- **SBOM + vulnerability gate** (`sbom.yml`, ported from emf.osgi#135): `./gradlew sbom` writes a
  CycloneDX SBOM of the workspace library's `required.bndrun` (= what consumers get) to
  `org.eclipse.fennec.util.workspace.library/generated/sbom/` via the `org.gecko.bnd.sbom` bnd
  exporter, which Gradle fetches into `cnf/cache/sbom-exporter/` and the bndrun `-include`s only
  once present (`cnf/sbom/plugin.bnd`) — resolve/build/release never load it. Trivy scans it and
  **fails on fixable HIGH/CRITICAL**; `bndVulnerabilities`/`bndUpdates` (`org.geckoprojects.bnd.update`
  Gradle plugin, micro policy by default, `-PbndUpdateScope=minor`) report the fixing versions.
  Both tools are `0.1.0-SNAPSHOT` from the Sonatype snapshot repo until released.
- **Hardening (in-repo):** top-level `permissions: contents: read` with minimal per-job
  escalation, `step-security/harden-runner`, all actions **SHA-pinned** with `# vX.Y.Z`
  comments, `concurrency` groups. `.github/dependabot.yml` keeps github-actions, gradle,
  and the docs-site npm deps current (it updates the pinned SHAs too).
- **Org-level** settings (branch protection on `main`/`snapshot`, secret scanning) live in
  the separate EF-managed `eclipse-fennec/.eclipsefdn` otterdog repo, not here.

## EMF ⇄ Protobuf (first utility)

Bundles: `org.eclipse.fennec.protobuf` (runtime core, plain Java), `org.eclipse.fennec.protobuf.ecore`
(the descriptor→Ecore **importer**, a separate design-time bundle), `org.eclipse.fennec.protobuf.osgi`
(the `Resource.Factory` service) and `org.eclipse.fennec.protobuf.osgi.tests` (a `testOSGi`
integration test that launches Felix and proves the factory registers + `.protobin` load/save
works through a Fennec `ResourceSet`). In the core, the descriptor/(de)serialization API is in
package `org.eclipse.fennec.protobuf` and `ProtobufResource` + `ProtobufResourceFactory` live in
`org.eclipse.fennec.protobuf.resource`; the importer (`ProtobufImporter` + `ImportOptions`) is the
`org.eclipse.fennec.protobuf.ecore` package in its own bundle. Package exports/versions are driven
by `@Export`/`@Version` on `package-info.java` (not `Export-Package` in `bnd.bnd`); the `.osgi`
bundle is the exception — it `Export-Package`s (inlines) the runtime packages so it is
self-contained/standalone (no separate core bundle needed at runtime), mirroring SOAP.
The three protobuf bundles pin `Import-Package: com.google.protobuf.*;version="[4.28,5)"` (#127):
only the stable 4.x runtime API is used, so the range must not follow the build version
(`version=latest` → `[4.36,5)` broke downstreams on 4.35.x). Lower bound verified by building +
testing against 4.28.3.

Schema-driven (de)serialization of EMF **instances** to Google Protocol Buffers, with
descriptors built **from the `EPackage`** via `DescriptorProtos` + `Descriptors.FileDescriptor`
+ `DynamicMessage` (no `protoc`, no generated classes). Scope: instance (de)serialization
**+ `.proto` schema export** **+ descriptor→Ecore import**. `.proto` *text* import is out of
scope (protobuf-java has no text parser), but `ProtobufImporter.fromDescriptorSet(byte[])`
derives dynamic `EPackage`s from a compiled `FileDescriptorSet` (`protoc --include_imports
--descriptor_set_out`) — for interop / bootstrapping. It is deliberately **structural** and
lossy (flat EClasses, every message field → containment, `int32`/`string` not re-widened,
`uint64`→`ELong`); field numbers are preserved as annotations. Key mapping decisions (see
`docs/protobuf-user-guide.md`):

- **Field numbers** from an `EAnnotation` (source `http://eclipse.org/fennec/protobuf`,
  key `fieldNumber`) — wire-stable; `getFeatureID()` is deliberately NOT used.
- Containment `EReference` → embedded message; non-containment → URI reference; `isMany` →
  `repeated`; unset-vs-default → proto3 `optional`; `EBigInteger`/`EBigDecimal` → `string`.
- Polymorphism / cross-package / subpackage / `EObject` refs → an `EObjectAny`/`EObjectRef`
  wrapper carrying a type discriminator (strategy `NAME` default, `URI`, `NUMERIC`;
  `smartCompression` on), resolved via the package registry; the nested object is serialized
  against its own package's schema. Config via `ProtobufContext` / `ProtobufResource` options
  or `EAnnotation` — feature filters `ignore`/`ignoreWrite`/`ignoreRead`/`forceWrite`/`forceRead`.
  Property names + annotation source (`http://eclipse.org/fennec/protobuf`) mirror the Fennec Codec.
- OSGi integration = a `Resource.Factory` annotated `@Component` + `@EMFConfigurator(
  configuratorType = RESOURCE_FACTORY, fileExtension=…, contentType=…)`, depending only on
  `org.eclipse.fennec.emf.osgi.api`; the `DefaultResourceFactoryRegistryComponent`
  whiteboard binds it automatically.

## SOAP / WSDL (second utility)

Bundles: `org.eclipse.fennec.soap` (runtime core, plain Java), `org.eclipse.fennec.soap.ecore`
(the WSDL/XSD→Ecore **converter**, a separate design-time bundle), `org.eclipse.fennec.soap.osgi`
(the `Resource.Factory` service) and `org.eclipse.fennec.soap.osgi.tests`. Same shape as Protobuf:
an importer plus a `Resource` that (de)serializes payloads — here through a **SOAP 1.1 envelope as
XML**. See `docs/soap-user-guide.md`.

- **Reuses the SOAP model**, does not rebuild it: bundle `org.xmlsoap.model` (group
  `org.eclipse.fennec.models`, package `org.xmlsoap.schemas.envelope`, SOAP 1.1), consumed via
  the already-enabled `fennecEMFModels` bnd library. The `Body` payload rides in its wildcard
  **`FeatureMap`** (`xsd:any`, lax) — not a typed reference.
- **Converter is its own bundle `org.eclipse.fennec.soap.ecore`** (package
  `org.eclipse.fennec.soap.ecore`) — deliberately split from the runtime because it needs
  `org.eclipse.xsd`, whose *greedy* optional `Require-Bundle` on `org.eclipse.core.runtime` does not
  resolve in a minimal Felix. So the runtime (`org.eclipse.fennec.soap`) has **no XSD dependency at
  all** and resolves cleanly; only consumers doing design-time WSDL import pull in the converter +
  `org.eclipse.xsd`. Dependency direction: `soap.ecore` → `soap` (for `SoapException`); the runtime
  never depends on the converter. (The workspace library ships only the runtime bundles, not the
  converter.)
- **`WsdlImporter`** (`fromWsdl`/`fromXsd` → `WsdlModel` with `EPackage`s + `SoapOperation`s). Types
  come from EMF's **`XSDEcoreBuilder`** (whose `XSDResourceImpl` also extracts schemas embedded in
  `<wsdl:types>`); the generated Ecore carries `ExtendedMetaData` for XML round-tripping. WSDL
  *operation* semantics aren't modelled by EMF, so a light DOM parse of `portType`/`operation` +
  `message`/`part` resolves each operation to its request/response `EClass` (document/literal).
  Attribute types are the EMF XML datatypes (`String`/`Int`/… from `org.eclipse.emf.ecore.xml.type`),
  not the Ecore `E*` types.
- **`SoapResource` / `SoapResourceFactory`** (`org.eclipse.fennec.soap.resource`, extension
  `.soap`, content type `application/soap+xml`): `save` wraps the content EObjects (copies) in an
  `Envelope`/`Body` and serializes via an EMF `XMLResource` **with `OPTION_EXTENDED_META_DATA`**
  (essential — otherwise EMF ignores the XSD element/namespace metadata); `load` unwraps `Body`
  content back into the contents. An incoming SOAP `Fault` is recorded via `getErrors()` and thrown
  as `IOException`. The carrier `XMLResource` shares the resource set's package registry (payload
  `EPackage`s must be registered — `WsdlModel.registerInto(resourceSet)`); the envelope package is
  auto-registered.
- **OSGi integration test** `org.eclipse.fennec.soap.osgi.tests` (Felix, via the bnd launcher):
  proves the factory is service-registered and wired into a Fennec `ResourceSet`, plus an empty
  envelope round-trip. Core mapping is covered by plain-JUnit (`WsdlImporterTest`,
  `SoapResourceTest`). **Gotcha:** an `.osgi.tests` bundle needs a tiny per-project `build.gradle`
  that points `testOSGi` at the *resolved* bndrun, else `./gradlew testOSGi` launches the raw
  bndrun and fails to assemble the framework runpath (`NoClassDefFoundError:
  org/osgi/framework/ServiceListener`):
  ```gradle
  def resolveTask = tasks.named("resolve.test") { outputBndrun = layout.buildDirectory.file("test.bndrun") }
  tasks.named("testOSGi") { bndrun = resolveTask.flatMap { it.outputBndrun } }
  ```
  The plain-JUnit test bundles also need `-testpath: assertj-core;version=latest` in their `bnd.bnd`
  for the IDE/bnd compile.

## Service client API (third strand)

`org.eclipse.fennec.service.api` — the **protocol-agnostic client face**: `ServiceClient`
(`operations()`, `invoke(op, EObject) → EObject`, `unwrap(nativeType)`, `close`),
`ServiceOperation` (name + request/response `EClass`), `ServiceInvocationException`. The importers'
operation descriptors implement `ServiceOperation`; per-protocol clients implement `ServiceClient`
(a future `InvocationDelegate`/DDSR-flavor engine is an implementation detail *behind* this face —
see `dim-knowledge-atlas/docs/discussion-service-fabric.md` for the big picture).

- **`org.eclipse.fennec.soap.client`** — `SoapServiceClient` (JDK `HttpClient` + `SoapResource`
  marshalling; `withSoapAction`). Tested end-to-end against a local JDK `HttpServer`.
- **`org.eclipse.fennec.openapi.ecore`** — `OpenApiImporter`: loads OpenAPI **3.0, 3.1 and 3.2**
  (#102) via the **fennecCodec `oas` model** (`org.eclipse.fennec.model.oas`, one
  `OasResourceFactoryImpl` per `OasVersion`, picked by sniffing the `openapi` member; Swagger 2.0 is
  rejected). The codec derives the Ecore during load (`components.getSchemasPackage()`, inline
  schemas in its `inline` sub-package) and links every use site to its classifier
  (`Schema.getClassifier()`), every `$ref` to its `target` and every operation to its `method`; the
  importer only links path operations to those classifiers — **never re-derive types from the schema
  text**. Consequence: data types are the codec's (`ELongObject`, `EIntegerObject`, … not `ELong`),
  and `OpenApiModel.generatedPackages()` (schemas + sub-packages + requests) is what must be
  registered/re-namespaced. Path-item parameters are merged in; explicit `security: []` lifts the
  global requirement; 3.2 `query`/`additionalOperations` are operations, `querystring` parameters
  and webhooks are skipped with a diagnostic. Needs a fennecCodec snapshot ≥ 2026-11-15 (emf.codec#321).
  Parameters fold into a **synthetic request EClass** (`<Name>Request`, features annotated
  `in=path|query|header|cookie|body`, source `http://eclipse.org/fennec/openapi`); body-only ops use
  the body EClass directly; array responses resolve to the item EClass + `responseMany`; scalar
  answers (`string`/`integer`/`number`/`boolean`, or arrays of them, also `text/plain`) get
  `responseDataType()` (an `EDataType`; `responseType` null). `array` parameters become
  many-valued attributes; a declared `style`/`explode` rides as annotation detail. `fromYaml`
  goes through the codec's `YamlFormatProvider` (`codec.yaml`). `components/securitySchemes` → `model.securitySchemes()` (raw model objects);
  each operation carries its **effective** requirements (`operation.security()`, own → global
  fallback) as plain `List<Map<schemeName, scopes>>` (alternatives = OR, entries = AND).
  **Requires a fennecCodec snapshot ≥ 2026-07-10**: older ones left schema-to-schema `$ref`
  features untyped (emf.codec#43) and dropped security-requirement scheme names (emf.codec#44) —
  both fixed upstream after emf.util filed the issues; the importer keeps only a safety net
  (`ensureTypedFeatures`: unresolvable `$ref` → `EObject`/`EString` + diagnostic, else
  `MetadataService.registerPackage` NPEs). Note: the `CODEC_FEATURE_VALUE_READERS` runtime option
  is still a no-op placeholder for references (emf.codec#45).
- **`org.eclipse.fennec.openapi.client`** — `OpenApiServiceClient` (JDK `HttpClient` + codec JSON).
  Serializes **without** the EMF type discriminator (`CodecOptions.CODEC_TYPE_INCLUDE=false`) —
  with `_type` on the wire real servers reject the body. Deserializes with
  `CodecResource.CODEC_ROOT_TYPE` = the operation's response EClass. **The answer picks the
  method:** `invoke` (one object), `invokeMany` (JSON array of objects → `List<EObject>`),
  `invokeValue` (scalar, JSON or plain text; `List` for scalar arrays) — the wrong one fails before
  HTTP and names the right one; `ServiceClient` itself stays `EObject`-only. Parameters are written
  per `style`/`explode` (`ParameterSerializer`; `deepObject` rejected). HTTP `>= 400` →
  `service.api.HttpStatusException` (status/body/contentType). **Auth:** `OpenApiAuth`
  credentials registered per scheme name (`withAuth`; single-scheme convenience overload) —
  `apiKey` / `basic` / `bearer(Supplier)` / `clientCredentials` (token from the flow's `tokenUrl`,
  cached until `expires_in`). Placement (header/query/cookie, names, tokenUrl) comes from the
  document; first satisfiable requirement alternative wins, empty alternative = anonymous OK,
  required-but-unregistered fails fast before HTTP. Callers building a request themselves use the
  public `client.authenticate(operation, OpenApiAuth.Target)` (same alternative selection) or
  `OpenApiAuth.apply(...)`. `authorization_code`/OIDC discovery
  deliberately out of scope (headless). **Transport** (#120): default is a JDK
  `HttpClient.newHttpClient()` (HTTP/2 — over plain `http` it offers `Upgrade: h2c`, which some
  servers answer with 400); the `(…, HttpClient)` constructors take the caller's client (version,
  proxy, timeouts, TLS; also used for token requests). `close()` closes **only a client it built
  itself** — a supplied one stays the caller's.
- **`org.eclipse.fennec.openapi.osgi`** — the first **client** OSGi bundle (Protobuf/SOAP `.osgi`
  register a `Resource.Factory`; OpenAPI has no resource of its own). A **config-driven**
  `@Component(configurationPolicy=REQUIRE) @Designate(factory=true)` implementing `ServiceClient`:
  each ConfigAdmin factory config for PID `OpenApiServiceClient` (`name`/`documentUrl`/`baseUri`/
  `format`/`auth[]`/`httpVersion`, auth entries `<scheme>=apiKey|bearer|basic|clientCredentials:<params>`,
  `httpVersion` = `1.1`|`2`|empty) imports one document and publishes one `ServiceClient` service;
  the component builds the `HttpClient`, hands it to the client and closes it itself on deactivate
  (also when activation fails part-way). The optional `name` is the stable,
  human-chosen client name (convention constant `ServiceClient.PROP_NAME`, DS auto-propagates it as
  service property; consumers like the emf.osgi-mcp tool bridge, see emf.osgi-mcp#15 / emf.util#11,
  select/label clients by it). It binds the framework's shared
  `MetadataWhiteboard` — added `OpenApiServiceClient(baseUri, model, MetadataWhiteboard)` for this
  (2-arg ctor delegates to it with a private `MetadataServiceFactory.create()`). **Isolation:** the
  importer stamps generated `schemas`/`requests` packages with *constant* nsURIs and
  `registerPackage` keys by nsURI, so the component rewrites them per config before registering
  (token = `name` if set — restart-stable — else `service.pid`; else two clients sharing the
  whiteboard collide); unregistered on deactivate. Inlines
  `openapi.client`/`openapi.ecore` (like SOAP) **from the buildpath — never keep a copy of a client
  class in its own `src/`**: it shadows the client bundle's (one did until #95–#100). `.osgi.tests` proves it end-to-end in Felix
  (ConfigAdmin factory config → import → codec (de)serialize → HTTP round-trip; **first repo OSGi
  test that runs the whole codec stack** — resolves via `resolve.test`, needs
  `-runsystempackages: com.sun.net.httpserver`; the codec's `MetadataServiceComponent` +
  `CodecAspectProviderComponent` supply the whiteboard). Sets the pattern for `soap.client`/`grpc`.
- **Dependency gotcha:** BSN `org.eclipse.fennec.model.metadata` exists from TWO sources
  (fennecCodec 0.1.0 with `api.MetadataService`, fennecEMFMetadata 1.0.0 without) — pin
  `version="[0.1,0.2)"` on build/test paths or `version=latest` picks the wrong one.
- **Remote tests** (`@Tag("remote")`, excluded from `build`; run `./gradlew remoteTest`): validate
  the design against public endpoints (Swagger petstore). Server-side outages are JUnit
  *assumptions* (skips), not failures. With `api_key`/bearer auth registered, all three petstore
  tests pass (2026-07-10) — including the write path that previously answered HTTP 500.
- **`org.eclipse.fennec.grpc`** — gRPC client **and** server in one runtime bundle (packages
  `…grpc.client`, `…grpc.server`, shared `…grpc.BareMarshaller`). `GrpcServiceClient` over an
  `io.grpc` `Channel`: the operations are the `GrpcMethod`s of a `ProtobufImport` (`GrpcMethod`
  implements `ServiceOperation`); EObjects ride as **bare** Protobuf messages via
  `ProtobufSchema.forPackage(...).writer().toBareBytes(...)` / `.reader().readBare(...)` — no
  protoc, no generated stubs, no DynamicMessage on the caller side. Lookup by full
  (`pkg.Service/Method`) or simple method name; `withDeadline(Duration)`; gRPC status →
  `ServiceInvocationException`; v1 unary only (streaming rejected with clear error).
  `GrpcServiceServer.forService(grpcService).unary(name, handler).definition()` yields a
  **transport-agnostic** `ServerServiceDefinition` (handler `StatusRuntimeException` passes
  through, other exceptions → INTERNAL; unregistered methods → UNIMPLEMENTED). Tested in-process
  (client + server) AND over a real Netty HTTP/2 localhost connection (`NettyRoundTripTest`).
  gRPC-over-servlet (port-sharing with Jetty/whiteboard) is possible via the experimental
  `grpc-servlet-jakarta` but hinges on container HTTP/2 + trailers (h2c prior-knowledge) — not
  validated yet, Netty is the recommended transport. **Dependency decision:** grpc-java jars
  from Central on build/test paths only (they carry NO OSGi metadata; upstream issue #1565 open
  since 2016) — at OSGi runtime the `io.grpc.core` + `io.grpc.netty` wrap bundles from
  `org.gecko.libraries` provide the packages (io.grpc.core merges
  api/core/stub/protobuf/protobuf-lite/util — `io.grpc` is a split package upstream and
  grpc-util's LoadBalancers are ServiceLoader-discovered; the transport is found via grpc's
  Class.forName fallback, no SPI-Fly). The wraps are published as
  `org.geckoprojects.libraries:io.grpc.core`/`io.grpc.netty` (central.sonatype.com snapshots,
  in `central.mvn`); the workspace library requires `org.eclipse.fennec.grpc` + `io.grpc.netty`,
  so consumers get the full closure incl. the official `io.netty.*` bundles +
  guava/gson/jsr305.
- **Next:** OData; the `SoapOperation`/`GrpcService`-`GrpcMethod`/`OpenApiOperation` descriptors
  are the decision-neutral raw material for the later `EOperation`-vs-DDSR projection.

## Git repositories (JGit)

Bundles: `org.eclipse.fennec.jgit` (the `GitService` API in `…jgit.api`, exceptions in
`…jgit.exceptions`, and the DS component implementing them — the impl is a *private* package,
unlike the other utilities), `org.eclipse.fennec.jgit.config` (example configurator config +
`launch.bndrun`) and `org.eclipse.fennec.jgit.test` (OSGi ITs: local repo, anonymous `git://`,
SSH). Plain-JUnit tests live in `org.eclipse.fennec.jgit/test`. See `docs/jgit-user-guide.md`.

Reading and writing files/commits/branches of a git repository through an OSGi service, no
working tree and no `git` binary. Factory component (PID `GitConfig`); `repo` decides the mode:
a URL (`git://`, `git@host:`, `ssh://`, `http(s)://`) builds an **in-memory mirror** populated by
fetch, anything else opens the repository **on disk**. Commits are written straight into the
object database (`GitCommitWriter`: in-core `DirCache` from the parent tree → `CommitBuilder` →
`RefUpdate` with the old head as expected value), which is what makes one code path serve both
modes — and why a local repository's working tree is never updated.

Decisions that are easy to undo by accident:

- **`org.eclipse.jgit.transport.sshd` is an *optional* Import-Package** (`bnd.bnd`), and every
  sshd type lives in `SshdSessionFactoryProvider` — a field type or method signature naming
  them would make MINA sshd + BouncyCastle mandatory just to *load* the component (#49). The
  consequence: nothing pulls the SSH stack in transitively any more, so every bndrun that wants
  `ssh://` must `-runrequires` **`org.eclipse.jgit.ssh.apache`** by name — `required.bndrun`
  (workspace library), `test.bndrun` and `launch.bndrun` all do. MINA's own BouncyCastle imports
  are optional too: **`bcpkix`** (+`bcutil`) is needed only for an *encrypted PKCS#8* key
  (`GitSshTransportTest.testEncryptedPkcs8Key` pins it); OpenSSH-format and classic PEM are
  parsed by MINA itself. SSH also needs `org.osgi.framework.bootdelegation=javax.*` (jgit's ssh
  bundle uses `javax.security.auth.*` without importing it) and SPI-Fly + ASM.
- **A local `repo` path is opened, never discovered** (#55): the search is bounded to the
  configured directory (ceiling = its parent), so it is that bare repository or that working
  tree's `.git`, and a path that is neither fails with a message naming the *resolved* path.
  Unbounded `findGitDir()` walks up and binds to whatever repository contains a mistyped or
  not-yet-created path — activation succeeds and commits land in the wrong object database.
- **`fetch()` never discards local work** (#46): it fetches into `refs/remotes/origin/*` and
  only fast-forwards the branch; a diverged branch is left alone and logged. `resetToRemote()`
  is the sole operation that drops local commits, `getRemoteHead()` reads the other side.
  Do not "simplify" the refspec back to `+refs/heads/*:refs/heads/*`.
- **Storage and mirroring are separate config** (#58): `repo` says where the repository *is*
  (URL → in-memory mirror, path → on disk), `remote` says what an on-disk one mirrors to, and
  `remoteUrl` (resolved once in `activate`) is the single notion every remote operation guards
  on — not `isRemote(config.repo())` or `fetchCmd == null`, which is what tied durability to
  having no remote. A `remote` on a URL `repo`, or a `remote` that is not a URL, fails
  activation. In disk+remote mode the activation fetch is best-effort (warn, keep serving the
  volume); for a mirror it stays fatal, since there would be nothing to serve.
- **A successful push updates the remote-tracking ref** (#59): the push goes to a *URL*, not to
  a configured remote, so jgit writes no tracking ref itself and a fetch would be the only thing
  that ever moves `refs/remotes/origin/<branch>`. `recordPushed()` moves it (`UP_TO_DATE`
  included — the remote demonstrably has the commit; a failure is logged, never thrown, because
  the push did succeed). Without it `getRemoteHead()` reports every pushed commit as unsent and
  `pushOnCommit=true` makes "diverged from the remote" fire from the first write onward.
- **A request that changes nothing writes no commit** (#45), unless `CommitRequest.allowEmpty`.
  `commit()` then returns the *unchanged* head.
- An **unborn branch is empty, not an error** (#41): `getFiles()` → empty listing with a `null`
  commit id, reads → `GitFileNotFoundException`, `getLog()` → empty. `getLog()` walks the
  configured branch, not `HEAD` (the mirror has no `HEAD`).
- `TreeResult` carries **blob ids** per file (#43) — the per-file content hash for ETags/change
  detection, free during the tree walk; `exists()`/`blobId()` answer without reading (#44).
- Exceptions split by *what happened to the data*: `GitWriteException` = nothing was recorded;
  `GitPushException` = the commit is local and a later `push()` completes it (#50);
  `GitConflictException` = the head moved, rebuild before sending.
- Blank config values mean "unset" (#42) — notably `privateKey`, since the shipped config
  substitutes an env var that is often empty.

## Ecore documentation generators

Bundles: `org.eclipse.fennec.emf.util.documentation.generators.{apis,markdown,html,mermaid,plantuml}`
plus the two DS components `.markdown.component` / `.html.component`, and the OSGi IT
`.osgi.tests`. Migrated from geckoprojects.org on branch `issue71_docs_generator_bundles_from_geckoprojects`
(2026-10-12). See `docs/documentation-generators-user-guide.md`.

Renders an `EPackage`/`EClassifier` as Markdown or an HTML page, optionally with a Mermaid or
PlantUML class diagram. Drives `model.atlas`'s documentation endpoints (model.atlas#363).

- **The generators are Xtend** (`src/**.xtend`), but the build compiles the **checked-in generated
  Java** in `xtend-gen/` (`src.xtend-gen: xtend-gen`) — there is no Xtend compiler in Gradle/bnd,
  only Ilenia's Eclipse regenerates it. **A change to a `.xtend` must be hand-mirrored into
  `xtend-gen/`**, or it compiles, tests green and does nothing. Plain-JUnit tests therefore need
  `com.google.guava` on `-testpath` (the Xtend runtime reaches into it; the `.component` bundles
  additionally need `xbase.lib` + the diagram generator bundles, which at runtime come through
  Import-Package).
- **`EcoreToDocumentationService` generates in memory**: `generateDocumentation(EPackage|EClassifier,
  mode) → CharSequence` is the primitive each component implements; the file-writing
  `doGenerateDocumentation(…, outputFolderRoot)` are `default` methods expressed in terms of it, so
  a request-scoped caller needs no writable directory. `doCreateOutputFile` writes with a single
  `Files.writeString(…, UTF_8, CREATE, WRITE, TRUNCATE_EXISTING)` — the former
  delete-then-create-then-write made concurrent callers for one package throw
  `FileAlreadyExistsException` or read back an empty document (regression test:
  `EcoreToDocumentationServiceTest.concurrentGenerationOfTheSamePackage`).
- **A generator declares what it can produce** (`getSupportedModes()` + `default requireSupported`),
  and each `generateDocumentation` implementation opens with `requireSupported(mode)`. The one enum
  spans both formats, so without it `HTML_WITH_PLANTUML_CLASS_DIAGRAM` was accepted, produced a
  document *without* a diagram and filed it under `ONLY_HTML_CLASS_OVERVIEW`'s name — silently
  overwriting it. **HTML+PlantUML is deliberately not implemented** (rationale in the user guide:
  an HTML page is its own renderer, and PlantUML there costs a second heavy renderer or an external
  render server that would receive the model's names). Adding it later = adding the value to that
  set.
- The `*CodeGen` classes keep the diagram flavour in a **field**: not thread-safe, one instance per
  call (the components do this). The flavour is reset per call — do not drop the `else` branch in
  `configureClassDiagram`, or an instance reused for an overview-only run keeps the previous
  diagram.
- The deprecated `EClass` overloads delegate to the `EClassifier` ones; output is byte-identical
  for both generators (pinned by tests).
- The bundles are in the workspace library closure (`required.bndrun`) **on this branch**: only the
  two `.component` bundles are `-runrequires`, the five they need (`apis`, `markdown`, `html`,
  `mermaid`, `plantuml`) plus `xbase.lib` come in transitively. Guava is deliberately absent — the
  Xtend runtime needs it only on the *test* path, no generator bundle imports `com.google.common`.
  Re-resolving was blocked until the `openapi.client` compile error was fixed (#73,
  `SecuritySchemeType` gained a `NULL` constant upstream; merged into this branch). Until the PR
  lands on `snapshot`, **model.atlas keeps copying the jars by hand** — the closure is only
  published from `snapshot`.

## Generic mapping (moved from emf.streaming, #84)

Bundles: `org.eclipse.fennec.mapping` (plain-Java engine), `.mapping.ocl` (OCL `ExpressionEvaluator`
on the M2X engine), `.mapping.osgi` (whiteboards + `MappingRegistry`) and `.mapping.osgi.tests`.
BSNs kept from emf.streaming (which drops its copies once these snapshots are on Sonatype); the
packages stay at `0.1.0`, the bundles take emf.util's `base-version`. No dependency on
`org.eclipse.fennec.stream*`. See `docs/mapping-user-guide.md`.

- **The model is external:** `org.eclipse.fennec.mapping.model` (fennec.models#14,
  `0.1.1-SNAPSHOT`, `;version=latest`) extends `org.eclipse.fennec.atlas.configuration.model`'s
  `DataTransformation`. emf.streaming's own copy of the model is 0.1.0, so the two never collide.
  Model changes go to fennec.models, not here.
- **Value ladder** (`ValueExtractor`): `produce` (first *declared* producer — expression, else
  function, else feature path; *not* a fallback chain) → `extract` (constant if nothing produced, else
  `converterId`) → `toTarget` (`targetConverterId`, coercion). Unknown function = no value; unknown
  converter = value passes unconverted (logged once). Do not "unify" these — they are deliberate.
- **The engine has no expression language**: `ExpressionEvaluator` is implemented only in
  `mapping.ocl`, so the core resolves without OCL (expressions then yield nothing). The OCL
  component reaches `OclEngine` as a DS *service*, which the resolver does not follow — every
  bndrun (and the workspace library's `required.bndrun`) must `-runrequires`
  `org.eclipse.fennec.m2x.ocl.engine` + `.parser` by name. M2X is pinned per artifact in
  `central.mvn` (not the `fennecM2X` library, whose index is larger).
- **`RegistryMappings`** (PID `FennecMappingRegistry`) reads mappings from the emf.osgi
  `EObjectRegistry` named `fennec-mappings` (override via `registry.target`), validates each and
  never changes them; it needs a `MetadataService` for the `emf.fingerprint` filter.
- `org.eclipse.fennec.mapping` + `.mapping.ocl` are in `coverageFloorBundles`.
