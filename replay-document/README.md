# replay-document

The document kit reads and writes structured data: configuration files, state
files, messages and reports. `replay-api` exports it, so plugins built on the
framework can use it; the replay format and tools use it without the plugin
API. Its root package is `dev.voldechse.replayframework.api.document`.

![A codec turns a Java value into a tree of nodes and back. A document format, JSON, turns the tree into text and back.](../docs/images/document-kit.svg)

- **A wrong value is an error, never a silent default.** Every error names the
  place: `storage.targets[1].port: expected integer, got string`.
- **Everything is immutable.** Documents, nodes, fields and codecs can be
  shared between threads and kept in constants.
- **The format is separate.** Nodes and codecs know nothing about JSON; JSON is
  one `DocumentFormat`. No public signature carries a type of the underlying
  parser, Gson.

## Packages

| Package (below `api.document`) | Contents |
|---|---|
| *(root)* | `Codec` with its combinators, `Field`, `DocumentException` |
| `node` | `Node` and its kinds, `Document` |
| `codec` | `Codecs` (common types), `ObjectCodec`, `UnionCodec` |
| `type` | `ValueType`, a Java type with its type arguments |
| `codec.reflect` | `RecordCodec`, `TypeCodecs`, `@DocumentName`, `@DocumentIgnore`, `@DocumentNullable`: codecs derived from Java types |
| `schema` | `Schema` |
| `migration` | `Migrations`, `Migration` |
| `format` | `DocumentFormat`, `Style`, `ParseOptions`, `DuplicateKeys`; no format itself |
| `format.json` | `JsonFormat` |
| `io` | `Documents`: files, text and bytes in JSON |

The root package and `node` form the core and depend on each other. Every other
package builds on packages below it:

```mermaid
flowchart TD
    io --> json["format.json"]
    io --> codec
    json --> format
    reflect["codec.reflect"] --> codec
    reflect --> type
    migration --> codec
    format --> core["core: root and node"]
    codec --> core
    schema --> core
```

A new format is a package next to `format.json`; a new kind of codec is a
package next to `codec.reflect`.

## Nodes

A document is a tree of `Node`s:

| Node | JSON | Notes |
|---|---|---|
| `Document` | object | keys keep their order |
| `ArrayNode` | array | |
| `StringNode` | string | |
| `NumberNode` | number | a `BigDecimal`: `0.1` stays `0.1`, large integers stay exact |
| `BooleanNode` | `true`, `false` | |
| `NullNode` | `null` | |

`Node` and `ValueNode`, the common type of strings, numbers and booleans, are
sealed, so a `switch` over a node is checked by the compiler.

```java
Document arena = Document.builder()
        .put("name", "pit")
        .put("size", 16)
        .put("spawn", ArrayNode.of(NumberNode.of(0), NumberNode.of(64), NumberNode.of(0)))
        .build();

Document bigger = arena.with("size", NumberNode.of(32));   // arena is unchanged
Document merged = defaults.merge(fromFile);                  // nested objects merge too
```

## Fields

A `Field<T>` is a typed key: name, codec, and optionally a default, checks
and former names. Keep fields in constants.

```java
static final Field<String> HOST = Codecs.STRING.field("host").withDefault("localhost");
static final Field<Integer> PORT = Codecs.INT
        .validate(port -> port > 0 && port < 65536, "must be a port")
        .field("port")
        .withAliases("db-port");          // the name used before

int port = document.require(PORT);      // value, default, or an error
Optional<String> host = document.get(HOST);
Document storage = config.section("storage");
```

| Stored value | `get(field)` | `require(field)` |
|---|---|---|
| fits | the value | the value |
| absent or `null`, with default | the default | the default |
| absent or `null`, without default | empty | error `MISSING` |
| wrong type | error `WRONG_TYPE` | error `WRONG_TYPE` |
| fails a check | error `INVALID` | error `INVALID` |

## Codecs

A `Codec<T>` turns a value into a node and back. `Codecs` holds the common
ones:

| Codec | Value | Written as |
|---|---|---|
| `STRING`, `BOOLEAN` | | |
| `INT`, `LONG`, `SHORT`, `BYTE`, `BIG_INTEGER` | whole numbers | `1.5` and out-of-range values are rejected, not rounded |
| `DOUBLE`, `FLOAT`, `BIG_DECIMAL` | numbers | as short as they read back: `0.1f` is `0.1`; infinity and NaN are rejected |
| `UUID_CODEC` | `UUID` | `"123e4567-e89b-12d3-a456-426614174000"` |
| `INSTANT`, `DURATION` | `Instant`, `Duration` | ISO-8601: `"2026-12-07T10:15:30Z"`, `"PT15S"` |
| `URI_CODEC`, `BYTES` | `URI`, `byte[]` | text, Base64 |
| `key()` | Adventure `Key` | `"minecraft:overworld"` |
| `enumOf(type)` | enum | the constant's name; case is ignored on reading |
| `DOCUMENT`, `ARRAY`, `NODE` | nodes as they are | |

Codecs combine:

```java
Codec<List<Integer>> ports = Codecs.INT.listOf();
Codec<Map<String, Duration>> timeouts = Codecs.DURATION.mapOf();
Codec<Map<UUID, Integer>> scores = Codecs.mapOf(UUID::toString, UUID::fromString, Codecs.INT);
Codec<Optional<String>> nickname = Codecs.STRING.optional();       // null ↔ empty
Codec<WorldName> worlds = Codecs.STRING.xmap(WorldName::new, WorldName::value);
Codec<String> slug = Codecs.text("slug", Slug::toString, Slug::parse);
```

An exception thrown in `xmap` or `text` becomes an `INVALID` error with its
path. Lists, sets and maps add the index or key to the path of a failing
element. Sets reject duplicates.

### Shapes

`Codec.shape()` tells what the nodes of a codec look like, so that a tool can
build an input for a value without knowing its Java type. The metadata editor
of the viewer does this. The ready-made codecs, records, unions and containers
tell their shape; `xmap`, `validate` and `optional` keep it.

A codec made with `Codec.of` or written by hand says `Shape.any()`, for which
a tool offers raw JSON. `shaped` adds the shape:

```java
Codec<Colour> colour = Codec.<Colour>of("colour", Colour::toNode, Colour::fromNode)
        .shaped(() -> Shape.text(Shape.Format.PLAIN));
```

A shape guides and does not validate: the codec stays the judge of a value.

## Records

`RecordCodec` maps a record through its components:

```java
record Target(Kind kind, @DocumentName("bucket-name") String bucket) {}

record Storage(
        String name,
        int port,
        Optional<Duration> timeout,
        List<Target> targets,
        @DocumentIgnore Cache cache) {}

Codec<Storage> codec = RecordCodec.of(Storage.class);
```

- Supported: every type from the table above, enums, nested and recursive
  records, `Optional`, `List`, `Set` and `Map` (keys: `String`, `UUID` or an
  enum).
- Other types need a codec:
  `RecordCodec.builder(Storage.class).codec(Cache.class, cacheCodec).build()`.
  An unsupported type fails when the codec is built, not when it is first
  used.
- Absent keys read as an empty `Optional`, list, set or map. All other
  components are required, except those marked `@DocumentNullable`: they
  read an absent key or `null` as `null` (not allowed on primitives). Use
  it for documents where `null` means "not set"; prefer `Optional`
  elsewhere.
- Writing leaves out empty `Optional`s and `null` components.
- `@DocumentName("key")` sets the key; `aliases` lists former keys.
  `@DocumentIgnore` leaves a component out, and it gets Java's default when
  read.
- Unknown keys are ignored, so files from newer versions still load.
  `strict()` rejects them.
- A check in the compact constructor that throws becomes an `INVALID` error.

## Any Java type

`TypeCodecs` derives a codec for any type `RecordCodec` supports in a
component, not just for records: a `List<Round>`, a `Map<UUID, Set<String>>`.
A `Class` cannot carry type arguments, so a generic type is written as a
`ValueType`, an anonymous subclass that keeps them:

```java
ValueType<Map<UUID, List<Round>>> type = new ValueType<>() {};

Codec<Map<UUID, List<Round>>> codec = TypeCodecs.standard().codec(type);
Codec<Storage> storage = TypeCodecs.standard().codec(Storage.class);
```

- Every call derives a new codec, so keep the one you use, in a constant for
  instance. Nothing is cached: a cache would keep the classes of a disabled
  plugin in memory. `RecordCodec.of` works the same way.
- `TypeCodecs.builder().codec(Cache.class, cacheCodec).build()` adds codecs
  for further types, used wherever the type occurs, also inside lists and
  records. `.strict()` makes every derived record codec strict.
- `ValueType.of(int.class)` equals `ValueType.of(Integer.class)`. Two
  `ValueType`s are equal when their types are, so they work as map keys.
- A type variable is refused: `new ValueType<List<T>>() {}` inside a generic
  method throws, because `T` is unknown at runtime.

[Metadata keys](../docs/metadata.md#register-keys-during-plugin-setup) are declared
with these types.

## Classes and variants

`ObjectCodec` covers classes that are not records:

```java
static final Codec<Arena> ARENA = ObjectCodec.<Arena>builder("Arena")
        .field(NAME, Arena::name)
        .field(SIZE, Arena::size)
        .build(document -> new Arena(document.require(NAME), document.require(SIZE)));
```

`UnionCodec` covers sealed types. A discriminator key, `type` by default,
names the variant and is written first:

```java
sealed interface Target permits Disk, S3 {}

static final Codec<Target> TARGET = UnionCodec.builder(Target.class)
        .variant("disk", Disk.class, RecordCodec.of(Disk.class))
        .variant("s3", S3.class, customS3Codec)
        .build();

// {"type": "s3", "bucket": "replays"}
```

## Schemas

A `Schema` describes a configuration file. It reports every problem at
once, so a user fixes the file in one pass, and it produces the defaults:

```java
static final Schema CONFIG = Schema.builder()
        .field(LANGUAGE)
        .section("storage", Schema.builder().field(HOST).field(PORT).strict().build())
        .build();

Document file = Documents.readIfExists(path).orElse(Document.empty());
for (DocumentException problem : CONFIG.validate(file)) {
    logger.warning(problem.getMessage());          // storage.port: must be a port
}
Documents.write(path, CONFIG.withDefaults(file));   // shows every option, keeps the user's values
```

- A field without a default is required.
- A strict schema reports unknown keys at its level.
- `check(document)` throws the first problem and attaches the others as
  suppressed exceptions.
- `withDefaults` moves values found under a former name to the current name.

## Versions and migrations

Files that outlive a release carry a version. `Migrations` upgrades them
one step at a time:

```java
static final Migrations SNAPSHOTS = Migrations.builder(3)
        .assumeWhenAbsent(1)                       // files from before versions existed
        .step(1, document -> document.with("health", NumberNode.of(20)))
        .step(2, document -> document.without("xp")
                .with("experience", document.node("xp").orElse(NumberNode.of(0))))
        .build();

Document current = SNAPSHOTS.migrate(Documents.read(path));   // {"version": 3, ...}
```

A document newer than the current version is rejected: an older plugin must
not drop what a newer one wrote. Write with `stamp(document)`, which puts
the version first.

## Files and text

`Documents` reads and writes UTF-8 JSON:

```java
Storage storage = Documents.read(path, STORAGE);         // file → value
Documents.write(path, storage, STORAGE);                  // pretty, atomic, parent directories created
Optional<Document> maybe = Documents.readIfExists(path);
Document message = Documents.parse(text);
String compact = Documents.toJson(node);
```

Writing is atomic: the text goes to a temporary file next to the target,
which then replaces it. A crash leaves the old file or the new one, never
half of each.

## Format and styles

`DocumentFormat` (package `format`) is what every format offers: reading,
writing in a `Style`, and `ParseOptions`. The only format is
`JsonFormat.standard()` (package `format.json`). It follows RFC 8259
strictly: no comments, no single quotes, no trailing commas, no `NaN`. A
leading byte order mark is skipped.

| Style | Use | Output |
|---|---|---|
| `COMPACT` | messages, stored formats | no whitespace; keys in order; no HTML escaping; numbers as Gson writes them: whole numbers in digits, others as a double prints them when that is exact (`1.0E-5`), else as given |
| `PRETTY` | files people edit | two-space indent, `\n` line breaks |
| `CANONICAL` | hashes, comparisons | compact, keys sorted, numbers normalized (`1.50` → `1.5`, `1E+2` → `100`) |

Input from untrusted sources, such as relay messages from a browser, gets
limits:

```java
DocumentFormat untrusted = JsonFormat.standard().withOptions(ParseOptions.DEFAULT
        .withMaxDepth(32)
        .withMaxLength(64 * 1024));
```

| Option | Default | Exceeded |
|---|---|---|
| duplicate keys | rejected (`LAST_WINS` possible) | `SYNTAX` |
| trailing data | rejected | `SYNTAX` |
| depth | 256 | `LIMIT` |
| length | unlimited | `LIMIT` |

## Errors

Every failure is a `DocumentException` with a kind, a path and a detail:

| Kind | Example |
|---|---|
| `MISSING` | `storage.port: required` |
| `WRONG_TYPE` | `storage.port: expected integer, got string` |
| `INVALID` | `storage.port: must be a port` |
| `UNKNOWN_FIELD` | `storage.prot: unknown field` |
| `SYNTAX` | `duplicate key "port" at line 3 column 9 path $.storage.port` |
| `LIMIT` | `longer than 65536 characters` |

`path()` returns the keys and indexes as a list, `pathString()` as text
(`targets[1].kind`), `detail()` the message without the path.
