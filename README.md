# json-stream-repair

Language models return JSON that is cut off, wrapped in prose or a code fence, or written like a
Python dict. They also return it a few characters at a time, while a UI wants to show what is there
already. This Java library handles both with a single incremental parser:

- `feed` text in chunks of any size. Where it is split never changes the result.
- `snapshot` the value so far, as an immutable tree in which every node says whether it is complete.
- `finish` to get the repaired value and a log of every repair.

Valid JSON is never changed. By default, only repairs that should lose nothing are made: input
that is cut off, ambiguous or holds several values fails with a clear exception instead of giving a
plausible wrong value. [What is guaranteed](#what-is-guaranteed) says where that has limits. The core has no dependencies. Adapters bind to Jackson 2 or 3.

It needs Java 17 or newer. The full build and all tests pass on JDK 17 and 21.

## Install

The library is not on Maven Central yet. Build it with
JDK 17 or 21 and Maven:

```sh
mvn install
```

Then depend on the module you need. The Jackson adapters bring in the core.

```xml
<dependency>
  <groupId>io.github.vieiradsousa</groupId>
  <artifactId>json-stream-repair-core</artifactId> <!-- or -jackson2, -jackson3 -->
  <version>0.1.0</version>
</dependency>
```

| Artifact | Java module | Tested with |
|---|---|---|
| `json-stream-repair-core` | `jsonstream` | |
| `json-stream-repair-jackson2` | `jsonstream.jackson2` | Jackson 2.21.10 |
| `json-stream-repair-jackson3` | `jsonstream.jackson3` | Jackson 3.3.1 |

## Quick start

Save this as `QuickStart.java`:

```java
import jsonstream.*;

public class QuickStart {
    public static void main(String[] args) {
        // A whole string
        System.out.println(JsonRepair.repair("Sure! ```json\n{name: 'Ann', tags: ['x', 'y',]}\n```"));

        // A stream
        JsonStreamParser parser = new JsonStreamParser();
        for (String chunk : new String[] {"{\"title\": \"Hel", "lo\", \"pages\": 1", "2, \"done\": True}"}) {
            parser.feed(chunk);
            JsonObject soFar = (JsonObject) parser.snapshot().orElseThrow();
            for (JsonObject.Member member : soFar.members()) {
                System.out.print(member.name() + "=" + member.value()
                        + (member.value().isComplete() ? "  " : "...  "));
            }
            System.out.println();
        }
        RepairResult result = parser.finish();
        System.out.println(result.value());
        result.repairs().forEach(System.out::println);
    }
}
```

After `mvn verify` or `mvn install` in this directory, run it there with:

```sh
java -cp json-stream-repair-core/target/json-stream-repair-core-0.1.0.jar QuickStart.java
```

It prints:

```text
{"name":"Ann","tags":["x","y"]}
title="Hel"...  
title="Hello"  pages=1...  
title="Hello"  pages=12  done=true  
{"title":"Hello","pages":12,"done":true}
Repair[kind=NONSTANDARD_LITERAL, offset=40, message=Translated literal]
```

## Using this for tool calls

A tool call must not run on a value that is incomplete, or that is one of several guesses. The
defaults are made for this. With Jackson 3 (for Jackson 2, use `Jackson2Binder` and the Jackson 2
`ObjectMapper`):

```java
record Transfer(String to, BigDecimal amount, Boolean confirm) {}

Transfer parseToolCall(String modelOutput) {
    RepairOptions options =
            RepairOptions.builder().duplicateKeys(DuplicateKeys.REJECT).build();
    RepairResult result = JsonRepair.parse(modelOutput, options);
    if (!result.value().isComplete()) {
        throw new IllegalStateException("The tool call was cut off");
    }
    Transfer transfer = new Jackson3Binder(mapper).bind(result.value(), Transfer.class);
    if (transfer == null || transfer.to() == null || transfer.amount() == null
            || transfer.confirm() == null) {
        throw new IllegalArgumentException("The tool call lacks an argument");
    }
    return transfer;
}
```

- `parse` throws a `JsonRepairException` if the input is cut off, holds several values, or shows signs
  that data would be lost or guessed. Ask the model again.
- The null checks are needed. The input `null` is valid JSON, and a stray `{}` in prose, as in
  `I can't. function f() {}`, is read as an empty object.
- With these options, cut-off input already makes `parse` throw. The `isComplete()` check keeps the
  code safe if somebody allows truncation later.
- `DuplicateKeys.REJECT` is not the default, because repeated keys are valid JSON.
- Use boxed types, such as `Integer`, so that the checks work. A member that is absent leaves a primitive
  `int` at 0, which looks like a real value.
- Repaired JSON is well-formed, not right. Validate the values as you would any other input.
- When streaming, do not act on a snapshot, even a complete one. Later text may show that it was only
  one of several values. Only `finish` accepts the input.

### What is guaranteed

With the default options, always:

- Valid JSON is accepted unchanged, within the limits.
- If the input ends, or its code fence closes, while a container or string is open, `parse` throws.
- If a second top-level value is recognised, `parse` throws.
- Every repair that was made is in the log.

Finding lost data is a heuristic. It looks for traces such as commas, quoted keys and unmatched
brackets, so it can miss some:

- Loose words outside the value count as prose, even if they were data once: `["a"] b"` gives `["a"]`,
  and `foo(5, {"a": 1})` gives `{"a": 1}`.
- A comment of plain words is dropped, even if it was meant as data: `{"a": 1 // b: 2` and a line break,
  then `}`, gives `{"a": 1}`.
- Input that is valid JSON by accident is not questioned. `[1,234]` has two elements, and in
  `"C:\new\temp"`, `\n` is a line break and `\t` a tab.

If that is not acceptable, use `RepairOptions.strict()`, or disallow `SURROUNDING_TEXT` and `COMMENT`.

### Harmless input that is refused

The defaults would rather refuse too much. Expect an exception for:

- JSON in the model's visible reasoning, or a second snippet after the answer;
- JSON Lines (NDJSON), unless you set `multipleValues(MultipleValues.ARRAY)`;
- `data["a"]` or `"x":` in the prose, and a quoted word and a comma just before the value;
- `[INFO] {"a": 1}` at the start of the input;
- unquoted values, such as `{"status": active}`;
- a short number in brackets as the whole answer in prose, such as `The answer is [42]`;
- `#` comments, and other comments that hold a quoted word, a bracket, or a number at the start or
  after a comma, such as `// 5 minutes`;
- strings with an unknown escape, such as the regular expression `"\d+"`.

`JsonRepair.repair(String)` has the same safe defaults, but returns text only and discards the log.
Use `JsonRepair.parse` to see what was repaired.

## Snapshots

`isComplete()` is true once more input cannot change the node. Until then:

- A growing number shows its longest valid prefix. Growing `true`, `null` or unquoted text is left
  out, since its type is not known yet. A half-received key is left out too.
- If `UNESCAPED_QUOTE` is allowed, as in the lenient preset, a string that has its closing quote is
  still incomplete until the next character arrives, because the quote may belong to the text.
- With the lenient preset, an incomplete value may change type or shrink. `12` may become the text
  `12 apples`, and a string may lose its end when it turns out that its closing quote was missing.

If truncation is allowed, then after `finish`, `isComplete()` is false for exactly the parts that the
end of input cut off.

To show partial data as typed objects, leave out half-received strings and numbers:

```java
Page partial = new Jackson3Binder(mapper).omittingIncompleteScalars()
        .bind(parser.snapshot().orElseThrow(), Page.class);
```

A snapshot of a stream that needs a disallowed repair is not available, because `feed` throws. For
display, use `new JsonStreamParser(RepairOptions.lenient())`.

**Cost.** Feeding takes amortised linear time. A snapshot shares everything finished with the parser,
so it costs time proportional to the number of open containers, plus the length of an unfinished
number, but not to the size of the document. Calling `value()` on a growing string copies that string;
use `length()` if that is all you need. `toJson()` and the Jackson adapters walk the whole value.

## Jackson

`toNode` gives a tree, `bind` a typed object. Integers become `int`, `long` or `BigInteger` nodes, and
other numbers `BigDecimal` nodes, so that no digit is lost. Two effects differ from Jackson alone:

- An untyped target such as `Map<String, Object>` gets `BigDecimal` in place of `Double`.
- A number too large for a `double` target, such as `1e400`, becomes infinite with Jackson 2, as it
  does without this library. With Jackson 3 it throws, whereas Jackson 3 alone gives infinity.

As in Jackson, the integer `-0` becomes `0`. `-0.0` keeps its sign, but not its number of digits.

## Repairs

Each repair is logged as a `Repair(kind, offset, message)`. There are three presets:

| Preset | Allows |
|---|---|
| `RepairOptions.strict()` | Nothing: exactly RFC 8259, within the limits below. |
| `RepairOptions.defaults()` | The kinds classed as lossless. |
| `RepairOptions.lenient()` | Everything, including repairs that discard or guess data. For display. |

Input that needs a repair that is not allowed throws a `RepairNotAllowedException` that names it.

| Lossless kinds (see [the limits](#what-is-guaranteed)) | Lossy kinds (fail by default) |
|---|---|
| `SURROUNDING_TEXT`, `CODE_FENCE`, `COMMENT`, `NONSTANDARD_WHITESPACE`, `MISSING_COMMA`, `EXTRA_COMMA`, `MISSING_COLON`, `MISSING_BRACKET`, `QUOTE_STYLE`, `UNQUOTED_KEY`, `CONTROL_CHARACTER`, `NONSTANDARD_LITERAL`, `INVALID_NUMBER`, `EXTRA_BRACKET` | `TRUNCATED_INPUT`, `TRUNCATED_VALUE`, `DISCARDED_DATA`, `EXTRA_VALUE`, `STRAY_CHARACTER`, `MISSING_VALUE`, `UNQUOTED_STRING`, `UNESCAPED_QUOTE`, `UNTERMINATED_STRING`, `HASH_COMMENT`, `INVALID_ESCAPE`, `NON_FINITE_NUMBER` |

Start from any preset and change single kinds. This accepts cut-off input, and nothing else that is
lossy; check `isComplete()` on the result:

```java
RepairOptions options = RepairOptions.builder()
        .allow(RepairKind.TRUNCATED_INPUT, RepairKind.TRUNCATED_VALUE).build();
```

If a valid reading exists, it wins. For the rest, these rules decide. *Lossy* marks what fails by
default; the text then says what the lenient preset does. Lenient guesses look at most one token ahead,
and some are wrong.

| Input | Rule |
|---|---|
| Cut-off input | *Lossy.* Open containers and strings are closed. A key without a value, `tru` and a lone `-` are dropped. `1.` and `1e` become `1`. A last `10` is kept but logged, as it may have been `100`. Input counts as cut off whenever a container is open at the end, even if only a bracket is missing. |
| `[{"a": [1, 2}]` | A closing bracket further out closes what is open inside. |
| `[{"a": 1, {"b": 2}]` | The first object is closed. Elsewhere, a `{` in place of a key is skipped (*lossy*). |
| A closing bracket that closes nothing | *Lossy.* Skipped. A single one at the very end is not lossy, as in `{"a": 1}}`, if only white space or the closing fence follows and no prose comes before the value or its fence. |
| `{"a": [1}, "b": 2}` | *Lossy.* Text outside the value is taken for lost data, not prose, if it is joined to the value by a comma, holds a quoted key, or holds brackets that do not match or contain strings or keys. So is a string and a comma just before the value, as in `foo("x", {"a": 1})`. It is skipped. |
| Several top-level values | *Lossy.* This includes JSON in the model's visible reasoning. `multipleValues(...)` selects `FIRST` (the lenient choice), `LAST`, or `ARRAY`, which wraps the values only if there is more than one. A fenced value gets no preference. |
| Prose | Skipped. In it, `{` starts a value if a quote, `}`, a comment or `word:` follows; `[` does if a bracket, a quote, or a number or literal with a comma or `]` follows. `[docs](...)` stays prose, and so does `[1]` with up to three digits, which is more likely a citation. |
| Top-level scalar | Accepted if it stands at the start of the input, of a fence or after another value, and is alone on its line. |
| Code fence | Skipped. A closing fence between tokens ends the input, for what is still open. |
| Single and typographic quotes | They delimit strings. Inside a string delimited by `"`, they are plain text. |
| A quote inside a string | It closes the string if the next character other than white space is `,` `}` `]`, or `:` or `=` after a key; if a line ends in between; or if white space and then a quote, `{`, `[`, `/` or `#` follow. Otherwise it is text (*lossy*). |
| `{"a": "text, "b": 1}` | *Lossy.* An inner quote after a comma or a line break, followed by `":`, means that the string before it was not closed. |
| `{name: ...}` | A key without quotes is one word of letters, digits, `_`, `-`, `$` and `.`. Longer text is *lossy*. |
| Unquoted text as a value | *Lossy.* It runs to `,` `}` `]` or the end of the line. |
| `007`, `+1`, `0x1F`, `1_000`, `5"`, `5 apples`, `1 234` | *Lossy.* Text. |
| `.5`, `5.` | `0.5`, `5`. |
| Missing comma | Inserted between strings, brackets and members, and between numbers on separate lines. |
| `True`, `None`, `undefined`, ... | `true`, `false` or `null`. |
| `NaN`, `Infinity`, `-Infinity`, `nan`, `inf` | *Lossy.* `null`, or a string with `nonFinite(NonFinite.STRING)`. |
| `#` | *Lossy.* A comment to the end of the line. Directly after a colon it starts text, as in `#fff`. |
| Missing value | *Lossy.* `{"a": , ...}` gets `null`. The gap in `[1,,2]` is skipped. |
| Trailing comma, or a doubled one in an object | Skipped. |
| `"a" = 1`, `"a" => 1`, `"a" 1` | Read as `"a": 1`. |
| `\d` and other unknown escapes | *Lossy.* The backslash is kept as text. But `\'` becomes `'`, which is not lossy. |
| `//`, `/* */` | Comments between tokens. *Lossy* if one contains what looks like data: a double quote, a single quote that is no apostrophe in a word, a bracket, or a number at the start or after a comma. A comment that touches an unquoted value, as in `1/*x*/`, makes it text (*lossy*). |

`multipleValues(...)` and `nonFinite(...)` also allow the kind that they are about.

**Duplicate keys** are legal in RFC 8259, so they are no repair. The tree and `toJson()` keep every
member, and `get` and the Jackson adapters use the last. `DuplicateKeys.REJECT` throws instead.

**Valid JSON.** `JsonRepair.repair` returns valid input as the same string. `toJson()` writes compact
JSON with the same tokens: number text is kept digit for digit, and member order is kept. White space
and the spelling of escapes (`\u0041` or `A`) are not.

## Limits

Exceeding a limit throws a `JsonLimitException`. The defaults can be changed in `RepairOptions`:

| Limit | Default |
|---|---|
| `maxDepth` | 512 open containers |
| `maxTotalLength` | 4 Mi UTF-16 units |
| `maxStringLength` | 4 Mi UTF-16 units |
| `maxNumberLength` | 1,000 characters |
| `maxRepairs` | 100,000 |

**Memory.** Results of 4 Mi characters held between 61 MB (ordinary records) and 153 MB (an array of
one-digit numbers) of heap in our measurements on JDK 21, and use grows with the length. Lower
`maxTotalLength` if you parse many documents at once; most model output is far shorter.

The core and the conversion to Jackson trees use no recursion. Jackson's own binding of a tree to
typed objects may recurse, so keep `maxDepth` moderate there.

`feed`, `snapshot` and `finish` throw a `JsonRepairException` or a subclass for bad input, and an
`IllegalStateException` if the parser has already finished or failed. Input that holds no JSON value
at all is an error, not `null`.

## Known limitations

- The defaults cannot find every loss, and they refuse some harmless input. See
  [What is guaranteed](#what-is-guaranteed).
- Some faults are not recognised: a document whose own quotes are escaped (`{\"a\": 1}`), whose keys
  then keep the backslashes in lenient mode and are rejected by default; a missing opening bracket;
  `;` in place of a comma; and `...` as a placeholder.
- In prose, a value whose first token is also cut off, such as `Result: {na`, is not found.
- It reads characters, not bytes. Decoding, and invalid UTF-8, are up to the caller.
- There is no output formatting and no way to build or change trees.

## Tests

`mvn verify` runs:

- 76 hand-written failures as models produce them, with expected outputs, each split at every position
  under every preset, and each with every kind of repair disallowed in turn;
- 61 inputs that the defaults must reject, with the expected reason;
- 200,000 seeded documents with one to three structural faults, in which every key and scalar is unique:
  if the defaults accept one, all of them must be in the result, except loose words outside the value
  and plain comments;
- 50,000 seeded strings with backslashes that nobody escaped, and 100,000 seeded lists and objects with
  tokens such as `1 234`, `5"` and `+1555`: what the defaults accept must be exact, or valid JSON;
- the 318 parsing cases of [JSONTestSuite](https://github.com/nst/JSONTestSuite). Of these, 25 are not
  valid UTF-8 and are skipped, because the parser takes characters;
- seeded comparison with Jackson: 40,000 valid documents must pass unchanged under every preset, and
  strict mode must agree on 60,000 documents with one to three random edits;
- 200,000 seeded fuzz inputs with random options and splits, and snapshots after every character of
  30,000 inputs;
- CPU-time scaling: input 16 times as long may take at most 80 times as long (quadratic cost would
  take 256 times), on 52 mostly hostile shapes without snapshots and 12 with them.

There is no benchmark against other libraries.

## Alternatives

All of these are on Maven Central and worth a look, particularly if you do not need streaming:

- [io.github.haibiiin:json-repair](https://github.com/HAibiiin/json-repair): Java. Repairs a string and
  can extract JSON from text.
- [io.github.du00cs:json-repairj](https://github.com/du00cs/json-repairj): Java. A port of the widely
  used Python `json_repair`, with Jackson nodes as output. It has a stream-stable option, which its
  README describes as not tested.
- [io.cequence:json-repair](https://github.com/cequence-io/ws-client/tree/HEAD/json-repair): a Scala
  port of the same Python library, part of the ws-client project.
- [org.noear:snack4](https://github.com/noear/snack-jsonpath): a full JSON framework for Java, with
  JSONPath and JSON Schema. It reads some JSON5 features, such as unquoted keys and comments.

This summary follows their READMEs as of December 2026. They were not run or compared here.

## Licence

Apache-2.0, see [LICENSE](LICENSE). The tests include data under the MIT licence, see [NOTICE](NOTICE).
