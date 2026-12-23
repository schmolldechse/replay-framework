# Third-party notices

Replay Framework is licensed under the Apache License 2.0. The license text is
in [LICENSE](LICENSE). This file lists the third-party works that are
distributed with Replay Framework, resolved by it at runtime, or used only to
build it.

The list is generated from the resolved Gradle and Bun dependency metadata.
When a dependency is added, removed or upgraded, update this file in the same
change.

## 1. Distributed with the release artifacts

### 1.1 Replay Framework JARs

The framework JARs contain the project's own code. They do not bundle the
libraries that the runtime loads through Paper. Every JAR embeds
`META-INF/LICENSE`, `META-INF/NOTICE` and `META-INF/THIRD-PARTY.md`.

### 1.2 Replay Studio resource pack

| Work | Version | License | Notice in the pack |
|---|---|---|---|
| Outfit Bold | Outfit-Fonts, `wght=700` instance | SIL Open Font License 1.1 | `licenses/brand.txt` |
| Lucide icons | vendored SVGs | ISC; Feather-derived icons MIT | `licenses/lucide.txt` |
| Replay Framework | project version | Apache-2.0 | `licenses/replay-framework.txt` |

The pack contains the project's own art, item models and metadata. The two
third-party works above are the only external works in it.

### 1.3 Replay Viewer and Relay images

The viewer image bundles the following works. Their full license texts are in
[`replay-viewer/static/third-party.txt`](replay-viewer/static/third-party.txt),
which the image serves at `/third-party.txt`.

| Work | Version | License |
|---|---|---|
| Outfit (via Fontsource) | 5.3.0 | SIL Open Font License 1.1 |
| Source Sans 3 (via Fontsource) | 5.3.1 | SIL Open Font License 1.1 |
| IBM Plex Mono (via Fontsource) | 5.3.0 | SIL Open Font License 1.1 |
| Lucide | 1.87.0 | ISC; Feather-derived icons MIT |
| LayerChart | 2.16.0 | MIT |
| Svelte | 5.60.2 | MIT |
| SvelteKit | 3.5.2 | MIT |
| adapter-bun | 1.0.3 | MIT |
| Tailwind CSS | 4.3.5 | MIT |

The relay image contains the project's own TypeScript and the Bun runtime from
its base image. The base image's notices are part of the image.

### 1.4 Gradle wrapper (source repository)

| Work | Version | License |
|---|---|---|
| Gradle Wrapper | 9.9.0 | Apache-2.0 |

The wrapper JAR is committed so that a fresh clone builds without a local
Gradle installation. Its own `META-INF/LICENSE` is inside the JAR.

## 2. Resolved at runtime by Paper

The runtime JAR does not bundle these libraries. `paper-plugin.yml` uses the
framework's `PluginLoader` to resolve them from Maven Central at startup; the
coordinates are in `replay-libraries.txt` inside the JAR. Paper provides
Netty, Guava, Gson, SLF4J and the Checker Framework in its own version, and
the framework excludes them.

### 2.1 Direct dependencies

| Work | Version | License |
|---|---|---|
| Guice | 7.0.0 | Apache-2.0 |
| HikariCP | 7.0.2 | Apache-2.0 |
| Hibernate ORM | 7.2.24.Final | Apache-2.0 |
| Flyway Core / PostgreSQL | 13.3.0 | Apache-2.0 |
| PostgreSQL JDBC | 42.7.12 | BSD-2-Clause |
| AWS SDK for Java v2 – S3 | 2.54.2 | Apache-2.0 |
| sshj | 0.40.0 | Apache-2.0 |
| zstd-jni | 1.5.7-15 | BSD-2-Clause |

### 2.2 Transitive closure

| Work / module | Version | License |
|---|---|---|
| `aopalliance:aopalliance` | 1.0 | Public Domain |
| `com.fasterxml:classmate` | 1.7.1 | Apache-2.0 |
| `com.fasterxml.jackson.core:jackson-annotations` | 2.21 | Apache-2.0 |
| `com.sun.istack:istack-commons-runtime` | 4.1.2 | Eclipse Distribution License 1.0 |
| `jakarta.activation:jakarta.activation-api` | 2.1.4 | Eclipse Distribution License 1.0 |
| `jakarta.inject:jakarta.inject-api` | 2.0.1 | Apache-2.0 |
| `jakarta.persistence:jakarta.persistence-api` | 3.2.0 | EPL-2.0 or EDL-1.0 |
| `jakarta.transaction:jakarta.transaction-api` | 2.0.1 | EPL-2.0 or GPL-2.0 with Classpath Exception |
| `jakarta.xml.bind:jakarta.xml.bind-api` | 4.0.4 | Eclipse Distribution License 1.0 |
| `net.bytebuddy:byte-buddy` | 1.17.8 | Apache-2.0 |
| `org.antlr:antlr4-runtime` | 4.13.2 | BSD-3-Clause |
| `org.apache.httpcomponents.client5:httpclient5` | 5.6.4 | Apache-2.0 |
| `org.apache.httpcomponents.core5:httpcore5` / `httpcore5-h2` | 5.4.3 | Apache-2.0 |
| `org.bouncycastle:bcpkix-jdk18on` / `bcprov-jdk18on` | 1.80 / 1.80.2 | Bouncy Castle Licence |
| `org.eclipse.angus:angus-activation` | 2.0.3 | Eclipse Distribution License 1.0 |
| `org.flywaydb:flyway-database-cockroachdb` | 13.3.0 | Apache-2.0 |
| `org.glassfish.jaxb:jaxb-core` / `jaxb-runtime` / `txw2` | 4.0.6 | Eclipse Distribution License 1.0 |
| `org.hibernate.models:hibernate-models` | 1.0.1 | Apache-2.0 |
| `org.jboss.logging:jboss-logging` | 3.6.1.Final | Apache-2.0 |
| `org.reactivestreams:reactive-streams` | 1.0.4 | MIT-0 |
| `software.amazon.eventstream:eventstream` | 1.0.1 | Apache-2.0 |
| `tools.jackson.core:jackson-core` / `jackson-databind` | 3.1.5 | Apache-2.0 |

The AWS SDK closure contains the following modules, all version 2.54.2 and all
Apache-2.0:

`annotations`, `apache5-client`, `arns`, `auth`, `aws-core`,
`aws-query-protocol`, `aws-xml-protocol`, `checksums`, `checksums-spi`,
`crt-core`, `endpoints-spi`, `http-auth`, `http-auth-aws`,
`http-auth-aws-eventstream`, `http-auth-spi`, `http-client-spi`,
`identity-spi`, `json-utils`, `metrics-spi`, `netty-nio-client`, `profiles`,
`protocol-core`, `regions`, `retries`, `retries-spi`, `s3`, `sdk-core`,
`third-party-jackson-core`, `utils`, `utils-lite`.

## 3. Build-only tools

These tools are not part of any release artifact. Their licenses are recorded
for completeness only.

| Tool | Version | License |
|---|---|---|
| Gradle | 9.9.0 | Apache-2.0 |
| Paperweight Userdev | 2.0.0-beta.24 | LGPLv2.1 |
| run-paper | 3.1.0 | Apache-2.0 |
| JUnit Jupiter | 6.1.3 | EPL-2.0 |
| MockBukkit | 4.117.0 / 4.134.1 | MIT |
| Embedded PostgreSQL (Zonky) | 2.2.3 | Apache-2.0 |
| PostgreSQL | 18.7 | PostgreSQL License |
| S3Mock | 5.2.3 | Apache-2.0 |
| Apache MINA SSHD | 2.21.0 | Apache-2.0 |
| json-schema-validator | 1.5.9 | Apache-2.0 |
| Netty | 4.2.15.Final | Apache-2.0 |
| Bun | 1.5 | MIT |
| Vite | 8.4.2 | MIT |
| Storybook | 11 | MIT |
| Prettier | 3.10.2 | MIT |
| TypeScript | 6.0.3 | Apache-2.0 |
| resvg-js | 2.6.2 | MPL-2.0 |
| svelte-check | 4.7.9 | MIT |
| ajv | 8.20.0 | MIT |
| json-schema-to-typescript | 16 | MIT |

## 4. How this file is maintained

The runtime list is produced from the resolved Paper library configuration:

```powershell
.\gradlew.bat :replay-runtime-paper:dependencies --configuration loadedByPaper
```

The viewer list is produced from the installed Bun packages:

```powershell
cd replay-viewer
bun pm ls
```

Each license is read from the resolved POM (including its parent chain) or
from the package's `LICENSE`/`package.json` metadata, not from memory. A
dependency change that alters this list updates this file in the same pull
request.
