# Parameterised Variation Templates Implementation Plan

> **For agentic workers:** REQUIRED SUB-SKILL: Use
> subagent-driven-development (recommended) or executing-plans to
> implement this plan task-by-task. Each task follows TDD
> (test-driven-development) and uses ide-tooling for structural
> editing. Steps use checkbox (`- [ ]`) syntax for tracking.

**Spec:** `platform/docs/specs/issue-1141-parameterised-variation/2026-12-14-parameterised-variation-templates-design.md`
**Focal issue:** #1141 — Parameterised variation templates
**Issue group:** #1141

**Goal:** Enable the VariationCorpus to store structural patterns
(parameterised templates) alongside literal strings, so that confirmed
intents generalise to new parameter values without re-confirmation.

**Architecture:** Extend `VariationCorpus` with default methods for
template registration and lookup. Internally, parse template strings
into `List<PatternElement>` for type-aware token matching. The
confirmation flow (`TemplateBackedIntentFeedback`) derives templates
from `extractedFields` and registers them alongside literals. The
normaliser (`TemplateBackedIntentNormaliser`) gains a template lookup
fallback between mechanical matching and LLM.

**Tech Stack:** Java 21, Quarkus 3.39.3, CDI events, PatternElement
from rule-language-api

## Global Constraints

- platform-api must remain zero-dependency — all new types use strings,
  no casehubio imports
- All new interface methods are `default` with no-op bodies — backward
  compatible
- SlotType names passed as strings across the platform-api boundary
- Minimum 2 fixed words to register a template (over-generalisation
  guard)
- No adjacent unconstrained slots in a template (adjacent slot guard)
- Build: `./mvn clean install` from slot root (slot-local `.m2`)

---

## Batch 1: API types and sealed result (platform-api)

### Task 1: Add VariationLookupResult sealed interface and default methods to VariationCorpus

**Files:**
- Modify: `platform-api/src/main/java/io/casehub/platform/api/nlp/VariationCorpus.java`
- Create: `platform-api/src/main/java/io/casehub/platform/api/nlp/VariationLookupResult.java`
- Test: `platform-api/src/test/java/io/casehub/platform/api/nlp/VariationLookupResultTest.java`

**Interfaces:**
- Consumes: existing `VariationCorpus.lookup(String)`
- Produces: `VariationLookupResult` sealed interface with `LiteralMatch(String canonical)` and `TemplateMatch(String canonical, Map<String, String> extractedFields)` permits; `VariationCorpus.lookupWithTemplates(String input)` default method; `VariationCorpus.registerTemplate(String canonical, String templatePattern, Map<String, String> fieldTypes)` default method

- [ ] **Step 1: Write failing test for VariationLookupResult sealed permits**

```java
@Test
void literalMatchCarriesCanonical() {
    VariationLookupResult result = new VariationLookupResult.LiteralMatch("transfer-funds");
    assertInstanceOf(VariationLookupResult.LiteralMatch.class, result);
    assertEquals("transfer-funds", ((VariationLookupResult.LiteralMatch) result).canonical());
}

@Test
void templateMatchCarriesCanonicalAndFields() {
    var fields = Map.of("amount", "£100", "source", "A");
    VariationLookupResult result = new VariationLookupResult.TemplateMatch("transfer-funds", fields);
    assertInstanceOf(VariationLookupResult.TemplateMatch.class, result);
    assertEquals("transfer-funds", ((VariationLookupResult.TemplateMatch) result).canonical());
    assertEquals(fields, ((VariationLookupResult.TemplateMatch) result).extractedFields());
}

@Test
void exhaustiveSwitchCompiles() {
    VariationLookupResult result = new VariationLookupResult.LiteralMatch("x");
    String canonical = switch (result) {
        case VariationLookupResult.LiteralMatch l -> l.canonical();
        case VariationLookupResult.TemplateMatch t -> t.canonical();
    };
    assertEquals("x", canonical);
}
```

- [ ] **Step 2: Run test to verify it fails**

Run: `./mvn test -pl platform-api -Dtest=VariationLookupResultTest -DfailIfNoTests=false`
Expected: compilation failure — `VariationLookupResult` does not exist

- [ ] **Step 3: Create VariationLookupResult sealed interface**

```java
package io.casehub.platform.api.nlp;

import java.util.Map;
import java.util.Objects;

public sealed interface VariationLookupResult {

    record LiteralMatch(String canonical) implements VariationLookupResult {
        public LiteralMatch { Objects.requireNonNull(canonical, "canonical"); }
    }

    record TemplateMatch(String canonical,
                         Map<String, String> extractedFields) implements VariationLookupResult {
        public TemplateMatch {
            Objects.requireNonNull(canonical, "canonical");
            extractedFields = extractedFields != null ? Map.copyOf(extractedFields) : Map.of();
        }
    }
}
```

- [ ] **Step 4: Add default methods to VariationCorpus**

Add to `VariationCorpus.java`:

```java
default Optional<VariationLookupResult> lookupWithTemplates(String input) {
    return lookup(input).map(VariationLookupResult.LiteralMatch::new);
}

default void registerTemplate(String canonical, String templatePattern,
                              Map<String, String> fieldTypes) {}
```

- [ ] **Step 5: Add default methods to ManagedVariationCorpus**

Add to `ManagedVariationCorpus.java`:

```java
default Set<String> allTemplates(String canonical) { return Set.of(); }
default boolean removeTemplate(String canonical, String templatePattern) { return false; }
```

- [ ] **Step 6: Run tests to verify they pass**

Run: `./mvn test -pl platform-api -Dtest=VariationLookupResultTest`
Expected: PASS (3 tests)

- [ ] **Step 7: Run full platform-api test suite**

Run: `./mvn test -pl platform-api`
Expected: all tests pass — default methods do not break existing implementations

- [ ] **Step 8: Commit**

```bash
git add platform-api/src/main/java/io/casehub/platform/api/nlp/VariationLookupResult.java
git add platform-api/src/main/java/io/casehub/platform/api/nlp/VariationCorpus.java
git add platform-api/src/main/java/io/casehub/platform/api/nlp/ManagedVariationCorpus.java
git add platform-api/src/test/java/io/casehub/platform/api/nlp/VariationLookupResultTest.java
git commit -m "feat(api): add VariationLookupResult sealed interface and template default methods

Refs #1141"
```

---

## Batch 2: Template parsing, matching, and guards (variation-corpus)

### Task 2: Implement ParsedTemplate and TemplatePatternParser

**Files:**
- Create: `variation-corpus/src/main/java/io/casehub/platform/nlp/ParsedTemplate.java`
- Create: `variation-corpus/src/main/java/io/casehub/platform/nlp/TemplatePatternParser.java`
- Test: `variation-corpus/src/test/java/io/casehub/platform/nlp/TemplatePatternParserTest.java`

**Interfaces:**
- Consumes: `PatternElement.Literal`, `PatternElement.Slot`, `SlotType` from rule-language-api
- Produces: `ParsedTemplate(String canonical, String rawPattern, List<PatternElement> elements)`; `TemplatePatternParser.parse(String templatePattern, Map<String, String> fieldTypes) → ParsedTemplate`; `TemplatePatternParser.countFixedWords(List<PatternElement>) → int`; `TemplatePatternParser.hasAdjacentUnconstrainedSlots(List<PatternElement>) → boolean`

- [ ] **Step 1: Write failing tests**

```java
@Test
void parsesSimpleTemplate() {
    var fieldTypes = Map.of("amount", "MONEY", "source", "TEXT", "target", "TEXT");
    ParsedTemplate result = TemplatePatternParser.parse(
        "transfer-funds",
        "Transfer {amount} from {source} to {target}",
        fieldTypes);

    assertEquals("transfer-funds", result.canonical());
    assertEquals("Transfer {amount} from {source} to {target}", result.rawPattern());
    assertEquals(5, result.elements().size());
    assertInstanceOf(PatternElement.Literal.class, result.elements().get(0));
    assertInstanceOf(PatternElement.Slot.class, result.elements().get(1));
    assertEquals("amount", ((PatternElement.Slot) result.elements().get(1)).name());
    assertEquals(SlotType.MONEY, ((PatternElement.Slot) result.elements().get(1)).type());
}

@Test
void parsesTemplateWithNoSlots() {
    ParsedTemplate result = TemplatePatternParser.parse(
        "greet", "hello world", Map.of());
    assertEquals(2, result.elements().size());
    assertInstanceOf(PatternElement.Literal.class, result.elements().get(0));
    assertInstanceOf(PatternElement.Literal.class, result.elements().get(1));
}

@Test
void unknownSlotTypeDefaultsToAny() {
    var fieldTypes = Map.of("thing", "UNKNOWN_TYPE");
    ParsedTemplate result = TemplatePatternParser.parse(
        "test", "find {thing}", fieldTypes);
    assertEquals(SlotType.ANY, ((PatternElement.Slot) result.elements().get(1)).type());
}

@Test
void missingFieldTypeDefaultsToAny() {
    ParsedTemplate result = TemplatePatternParser.parse(
        "test", "find {thing}", Map.of());
    assertEquals(SlotType.ANY, ((PatternElement.Slot) result.elements().get(1)).type());
}

@Test
void countFixedWordsCountsOnlyLiterals() {
    var fieldTypes = Map.of("amount", "MONEY", "target", "TEXT");
    ParsedTemplate t = TemplatePatternParser.parse(
        "x", "Transfer {amount} to {target}", fieldTypes);
    assertEquals(2, TemplatePatternParser.countFixedWords(t.elements()));
}

@Test
void adjacentUnconstrainedSlotsDetected() {
    var fieldTypes = Map.of("a", "TEXT", "b", "TEXT");
    ParsedTemplate t = TemplatePatternParser.parse(
        "x", "do {a} {b} now", fieldTypes);
    assertTrue(TemplatePatternParser.hasAdjacentUnconstrainedSlots(t.elements()));
}

@Test
void adjacentConstrainedSlotsAllowed() {
    var fieldTypes = Map.of("amount", "MONEY", "name", "TEXT");
    ParsedTemplate t = TemplatePatternParser.parse(
        "x", "pay {amount} {name} now", fieldTypes);
    assertFalse(TemplatePatternParser.hasAdjacentUnconstrainedSlots(t.elements()));
}

@Test
void slotsWithLiteralBetweenNotAdjacent() {
    var fieldTypes = Map.of("a", "TEXT", "b", "TEXT");
    ParsedTemplate t = TemplatePatternParser.parse(
        "x", "set {a} to {b}", fieldTypes);
    assertFalse(TemplatePatternParser.hasAdjacentUnconstrainedSlots(t.elements()));
}
```

- [ ] **Step 2: Run test to verify it fails**

Run: `./mvn test -pl variation-corpus -Dtest=TemplatePatternParserTest -DfailIfNoTests=false`
Expected: compilation failure

- [ ] **Step 3: Implement ParsedTemplate record**

```java
package io.casehub.platform.nlp;

import io.casehub.rule.language.api.variation.PatternElement;
import java.util.List;
import java.util.Objects;

public record ParsedTemplate(
    String canonical,
    String rawPattern,
    List<PatternElement> elements
) {
    public ParsedTemplate {
        Objects.requireNonNull(canonical, "canonical");
        Objects.requireNonNull(rawPattern, "rawPattern");
        elements = List.copyOf(elements);
    }
}
```

- [ ] **Step 4: Implement TemplatePatternParser**

```java
package io.casehub.platform.nlp;

import io.casehub.rule.language.api.variation.PatternElement;
import io.casehub.rule.language.api.variation.SlotType;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

public final class TemplatePatternParser {

    private static final Pattern SLOT_PATTERN = Pattern.compile("\\{(\\w+)\\}");
    private static final Set<SlotType> UNCONSTRAINED = Set.of(
        SlotType.TEXT, SlotType.ANY, SlotType.NAME, SlotType.STATE,
        SlotType.THING, SlotType.PROPERTY, SlotType.VALUE);

    private TemplatePatternParser() {}

    public static ParsedTemplate parse(String canonical, String templatePattern,
                                        Map<String, String> fieldTypes) {
        List<PatternElement> elements = new ArrayList<>();
        Matcher matcher = SLOT_PATTERN.matcher(templatePattern);
        int lastEnd = 0;

        while (matcher.find()) {
            String before = templatePattern.substring(lastEnd, matcher.start()).trim();
            if (!before.isEmpty()) {
                for (String word : before.split("\\s+")) {
                    elements.add(new PatternElement.Literal(word));
                }
            }
            String slotName = matcher.group(1);
            SlotType type = resolveSlotType(slotName, fieldTypes);
            elements.add(new PatternElement.Slot(slotName, type));
            lastEnd = matcher.end();
        }

        String trailing = templatePattern.substring(lastEnd).trim();
        if (!trailing.isEmpty()) {
            for (String word : trailing.split("\\s+")) {
                elements.add(new PatternElement.Literal(word));
            }
        }

        return new ParsedTemplate(canonical, templatePattern, elements);
    }

    public static int countFixedWords(List<PatternElement> elements) {
        return (int) elements.stream()
            .filter(e -> e instanceof PatternElement.Literal)
            .count();
    }

    public static boolean hasAdjacentUnconstrainedSlots(List<PatternElement> elements) {
        for (int i = 0; i < elements.size() - 1; i++) {
            if (elements.get(i) instanceof PatternElement.Slot s1
                && elements.get(i + 1) instanceof PatternElement.Slot s2
                && UNCONSTRAINED.contains(s1.type())
                && UNCONSTRAINED.contains(s2.type())) {
                return true;
            }
        }
        return false;
    }

    private static SlotType resolveSlotType(String slotName,
                                             Map<String, String> fieldTypes) {
        String typeName = fieldTypes.get(slotName);
        if (typeName == null) return SlotType.ANY;
        try {
            return SlotType.valueOf(typeName);
        } catch (IllegalArgumentException e) {
            return SlotType.ANY;
        }
    }
}
```

- [ ] **Step 5: Run tests to verify they pass**

Run: `./mvn test -pl variation-corpus -Dtest=TemplatePatternParserTest`
Expected: PASS (8 tests)

- [ ] **Step 6: Commit**

```bash
git add variation-corpus/src/main/java/io/casehub/platform/nlp/ParsedTemplate.java
git add variation-corpus/src/main/java/io/casehub/platform/nlp/TemplatePatternParser.java
git add variation-corpus/src/test/java/io/casehub/platform/nlp/TemplatePatternParserTest.java
git commit -m "feat: add ParsedTemplate and TemplatePatternParser with guards

Refs #1141"
```

### Task 3: Implement TemplateMatcher with SlotType validation

**Files:**
- Create: `variation-corpus/src/main/java/io/casehub/platform/nlp/TemplateMatcher.java`
- Create: `variation-corpus/src/main/java/io/casehub/platform/nlp/SlotTypeValidator.java`
- Test: `variation-corpus/src/test/java/io/casehub/platform/nlp/TemplateMatcherTest.java`

**Interfaces:**
- Consumes: `ParsedTemplate`, `PatternElement.Literal`, `PatternElement.Slot`, `SlotType`
- Produces: `TemplateMatcher.match(String input, ParsedTemplate template) → Optional<Map<String, String>>`; `SlotTypeValidator.validates(SlotType, String tokenSpan) → boolean`

- [ ] **Step 1: Write failing tests**

```java
@Test
void matchesSimpleTemplate() {
    var template = TemplatePatternParser.parse("transfer-funds",
        "Transfer {amount} from {source} to {target}",
        Map.of("amount", "MONEY", "source", "TEXT", "target", "TEXT"));
    var result = TemplateMatcher.match("Transfer £100 from savings to current", template);
    assertTrue(result.isPresent());
    assertEquals("£100", result.get().get("amount"));
    assertEquals("savings", result.get().get("source"));
    assertEquals("current", result.get().get("target"));
}

@Test
void matchesMultiWordSlotValues() {
    var template = TemplatePatternParser.parse("transfer-funds",
        "Transfer {amount} from {source} to {target}",
        Map.of("amount", "MONEY", "source", "TEXT", "target", "TEXT"));
    var result = TemplateMatcher.match(
        "Transfer £100 from savings account to current account", template);
    assertTrue(result.isPresent());
    assertEquals("savings account", result.get().get("source"));
    assertEquals("current account", result.get().get("target"));
}

@Test
void rejectsWrongLiteral() {
    var template = TemplatePatternParser.parse("transfer-funds",
        "Transfer {amount} from {source} to {target}",
        Map.of("amount", "MONEY", "source", "TEXT", "target", "TEXT"));
    var result = TemplateMatcher.match("Send £100 from savings to current", template);
    assertFalse(result.isPresent());
}

@Test
void caseInsensitiveLiteralMatching() {
    var template = TemplatePatternParser.parse("transfer-funds",
        "Transfer {amount} to {target}",
        Map.of("amount", "MONEY", "target", "TEXT"));
    var result = TemplateMatcher.match("transfer £50 to savings", template);
    assertTrue(result.isPresent());
}

@Test
void rejectsInvalidSlotType() {
    var template = TemplatePatternParser.parse("transfer-funds",
        "Transfer {amount} to {target}",
        Map.of("amount", "MONEY", "target", "TEXT"));
    var result = TemplateMatcher.match("Transfer the form to HR", template);
    assertFalse(result.isPresent());
}

@Test
void rejectsExtraTokens() {
    var template = TemplatePatternParser.parse("transfer-funds",
        "Transfer {amount} to {target}",
        Map.of("amount", "MONEY", "target", "TEXT"));
    var result = TemplateMatcher.match("Transfer £50 to savings please", template);
    assertFalse(result.isPresent());
}

@Test
void rejectsMissingTokens() {
    var template = TemplatePatternParser.parse("transfer-funds",
        "Transfer {amount} from {source} to {target}",
        Map.of("amount", "MONEY", "source", "TEXT", "target", "TEXT"));
    var result = TemplateMatcher.match("Transfer £50", template);
    assertFalse(result.isPresent());
}
```

- [ ] **Step 2: Run test to verify it fails**

Run: `./mvn test -pl variation-corpus -Dtest=TemplateMatcherTest -DfailIfNoTests=false`
Expected: compilation failure

- [ ] **Step 3: Implement SlotTypeValidator**

```java
package io.casehub.platform.nlp;

import io.casehub.rule.language.api.variation.SlotType;
import java.util.Set;
import java.util.regex.Pattern;

public final class SlotTypeValidator {

    private static final Pattern MONEY_PATTERN = Pattern.compile(
        "^[£$€¥₹]?\\d+([.,]\\d+)?$|^\\d+([.,]\\d+)?\\s*(pounds?|dollars?|euros?|pence|cents?)$",
        Pattern.CASE_INSENSITIVE);
    private static final Pattern NUMBER_PATTERN = Pattern.compile("^\\d+([.,]\\d+)?$");
    private static final Set<String> NUMBER_WORDS = Set.of(
        "zero", "one", "two", "three", "four", "five", "six", "seven",
        "eight", "nine", "ten", "eleven", "twelve");
    private static final Set<SlotType> UNCONSTRAINED = Set.of(
        SlotType.TEXT, SlotType.ANY, SlotType.NAME, SlotType.STATE,
        SlotType.THING, SlotType.PROPERTY, SlotType.VALUE);

    private SlotTypeValidator() {}

    public static boolean validates(SlotType type, String tokenSpan) {
        if (tokenSpan == null || tokenSpan.isBlank()) return false;
        if (UNCONSTRAINED.contains(type)) return true;
        return switch (type) {
            case MONEY -> MONEY_PATTERN.matcher(tokenSpan.trim()).matches();
            case NUMBER -> NUMBER_PATTERN.matcher(tokenSpan.trim()).matches()
                || NUMBER_WORDS.contains(tokenSpan.trim().toLowerCase());
            case DATE -> isDateLike(tokenSpan.trim());
            case DURATION -> isDurationLike(tokenSpan.trim());
            default -> true;
        };
    }

    private static boolean isDateLike(String s) {
        String lower = s.toLowerCase();
        return lower.matches("\\d{4}-\\d{2}-\\d{2}")
            || lower.matches("\\d{1,2}/\\d{1,2}/\\d{2,4}")
            || Set.of("today", "tomorrow", "yesterday",
                "monday", "tuesday", "wednesday", "thursday",
                "friday", "saturday", "sunday").contains(lower);
    }

    private static boolean isDurationLike(String s) {
        return s.toLowerCase().matches("\\d+\\s*(hours?|minutes?|mins?|seconds?|secs?|days?|weeks?|months?)");
    }
}
```

- [ ] **Step 4: Implement TemplateMatcher**

```java
package io.casehub.platform.nlp;

import io.casehub.rule.language.api.variation.PatternElement;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.Optional;

public final class TemplateMatcher {

    private TemplateMatcher() {}

    public static Optional<Map<String, String>> match(String input,
                                                       ParsedTemplate template) {
        String[] tokens = input.trim().split("\\s+");
        Map<String, String> extracted = new LinkedHashMap<>();
        int tokenIdx = 0;

        for (int elemIdx = 0; elemIdx < template.elements().size(); elemIdx++) {
            PatternElement element = template.elements().get(elemIdx);

            if (element instanceof PatternElement.Literal lit) {
                if (tokenIdx >= tokens.length) return Optional.empty();
                if (!tokens[tokenIdx].equalsIgnoreCase(lit.word())) return Optional.empty();
                tokenIdx++;
            } else if (element instanceof PatternElement.Slot slot) {
                if (tokenIdx >= tokens.length) return Optional.empty();
                String nextLiteral = findNextLiteral(template, elemIdx + 1);
                int endIdx;
                if (nextLiteral != null) {
                    endIdx = findLiteralPosition(tokens, tokenIdx, nextLiteral);
                    if (endIdx < 0) return Optional.empty();
                } else {
                    endIdx = tokens.length;
                }
                if (endIdx <= tokenIdx) return Optional.empty();
                String span = joinTokens(tokens, tokenIdx, endIdx);
                if (!SlotTypeValidator.validates(slot.type(), span)) return Optional.empty();
                extracted.put(slot.name(), span);
                tokenIdx = endIdx;
            }
        }

        if (tokenIdx != tokens.length) return Optional.empty();
        return Optional.of(Map.copyOf(extracted));
    }

    private static String findNextLiteral(ParsedTemplate template, int fromElemIdx) {
        for (int i = fromElemIdx; i < template.elements().size(); i++) {
            if (template.elements().get(i) instanceof PatternElement.Literal lit) {
                return lit.word();
            }
        }
        return null;
    }

    private static int findLiteralPosition(String[] tokens, int from, String literal) {
        for (int i = from; i < tokens.length; i++) {
            if (tokens[i].equalsIgnoreCase(literal)) return i;
        }
        return -1;
    }

    private static String joinTokens(String[] tokens, int from, int to) {
        StringBuilder sb = new StringBuilder();
        for (int i = from; i < to; i++) {
            if (i > from) sb.append(' ');
            sb.append(tokens[i]);
        }
        return sb.toString();
    }
}
```

- [ ] **Step 5: Run tests to verify they pass**

Run: `./mvn test -pl variation-corpus -Dtest=TemplateMatcherTest`
Expected: PASS (7 tests)

- [ ] **Step 6: Commit**

```bash
git add variation-corpus/src/main/java/io/casehub/platform/nlp/TemplateMatcher.java
git add variation-corpus/src/main/java/io/casehub/platform/nlp/SlotTypeValidator.java
git add variation-corpus/src/test/java/io/casehub/platform/nlp/TemplateMatcherTest.java
git commit -m "feat: add TemplateMatcher with SlotType validation

Refs #1141"
```

---

## Batch 3: Template-aware InMemoryManagedVariationCorpus

### Task 4: Add template storage and matching to InMemoryManagedVariationCorpus

**Files:**
- Modify: `variation-corpus/src/main/java/io/casehub/platform/nlp/InMemoryManagedVariationCorpus.java`
- Test: `variation-corpus/src/test/java/io/casehub/platform/nlp/InMemoryManagedVariationCorpusTest.java`

**Interfaces:**
- Consumes: `ParsedTemplate`, `TemplatePatternParser`, `TemplateMatcher`, `VariationLookupResult`
- Produces: Overridden `lookupWithTemplates(String)`, `registerTemplate(String, String, Map)`, `allTemplates(String)`, `removeTemplate(String, String)`

- [ ] **Step 1: Write failing tests**

```java
@Test
void registerTemplateAndLookup() {
    var corpus = new InMemoryManagedVariationCorpus();
    corpus.registerTemplate("transfer-funds",
        "Transfer {amount} from {source} to {target}",
        Map.of("amount", "MONEY", "source", "TEXT", "target", "TEXT"));

    var result = corpus.lookupWithTemplates("Transfer £50 from savings to current");
    assertTrue(result.isPresent());
    assertInstanceOf(VariationLookupResult.TemplateMatch.class, result.get());
    var tmatch = (VariationLookupResult.TemplateMatch) result.get();
    assertEquals("transfer-funds", tmatch.canonical());
    assertEquals("£50", tmatch.extractedFields().get("amount"));
    assertEquals("savings", tmatch.extractedFields().get("source"));
    assertEquals("current", tmatch.extractedFields().get("target"));
}

@Test
void literalMatchTakesPrecedenceOverTemplate() {
    var corpus = new InMemoryManagedVariationCorpus();
    corpus.register("transfer-funds", Set.of("Transfer £100 from A to B"));
    corpus.registerTemplate("transfer-funds",
        "Transfer {amount} from {source} to {target}",
        Map.of("amount", "MONEY", "source", "TEXT", "target", "TEXT"));

    var result = corpus.lookupWithTemplates("Transfer £100 from A to B");
    assertTrue(result.isPresent());
    assertInstanceOf(VariationLookupResult.LiteralMatch.class, result.get());
}

@Test
void templateMatchWhenNoLiteral() {
    var corpus = new InMemoryManagedVariationCorpus();
    corpus.register("transfer-funds", Set.of("Transfer £100 from A to B"));
    corpus.registerTemplate("transfer-funds",
        "Transfer {amount} from {source} to {target}",
        Map.of("amount", "MONEY", "source", "TEXT", "target", "TEXT"));

    var result = corpus.lookupWithTemplates("Transfer £250 from C to D");
    assertTrue(result.isPresent());
    assertInstanceOf(VariationLookupResult.TemplateMatch.class, result.get());
}

@Test
void allTemplatesReturnsRegisteredPatterns() {
    var corpus = new InMemoryManagedVariationCorpus();
    corpus.registerTemplate("transfer-funds",
        "Transfer {amount} from {source} to {target}",
        Map.of("amount", "MONEY", "source", "TEXT", "target", "TEXT"));
    assertEquals(Set.of("Transfer {amount} from {source} to {target}"),
        corpus.allTemplates("transfer-funds"));
}

@Test
void removeTemplateRemovesIt() {
    var corpus = new InMemoryManagedVariationCorpus();
    corpus.registerTemplate("transfer-funds",
        "Transfer {amount} from {source} to {target}",
        Map.of("amount", "MONEY", "source", "TEXT", "target", "TEXT"));
    assertTrue(corpus.removeTemplate("transfer-funds",
        "Transfer {amount} from {source} to {target}"));
    assertTrue(corpus.allTemplates("transfer-funds").isEmpty());
}

@Test
void prefersMoreSpecificTemplate() {
    var corpus = new InMemoryManagedVariationCorpus();
    corpus.registerTemplate("transfer-funds",
        "Transfer {amount} to {target}",
        Map.of("amount", "MONEY", "target", "TEXT"));
    corpus.registerTemplate("transfer-funds",
        "Transfer {amount} from {source} to {target}",
        Map.of("amount", "MONEY", "source", "TEXT", "target", "TEXT"));

    var result = corpus.lookupWithTemplates("Transfer £100 from savings to current");
    assertTrue(result.isPresent());
    var tmatch = (VariationLookupResult.TemplateMatch) result.get();
    assertEquals(3, tmatch.extractedFields().size());
}
```

- [ ] **Step 2: Run test to verify it fails**

Run: `./mvn test -pl variation-corpus -Dtest=InMemoryManagedVariationCorpusTest#registerTemplateAndLookup -DfailIfNoTests=false`
Expected: FAIL — default no-op methods return empty

- [ ] **Step 3: Add template storage and matching implementation**

Add to `InMemoryManagedVariationCorpus`:

```java
private final ConcurrentHashMap<String, List<ParsedTemplate>> canonicalToTemplates = new ConcurrentHashMap<>();

@Override
public void registerTemplate(String canonical, String templatePattern,
                              Map<String, String> fieldTypes) {
    ParsedTemplate parsed = TemplatePatternParser.parse(canonical, templatePattern, fieldTypes);
    canonicalToTemplates.computeIfAbsent(canonical, k -> new CopyOnWriteArrayList<>()).add(parsed);
    lastUpdated = Instant.now();
}

@Override
public Optional<VariationLookupResult> lookupWithTemplates(String input) {
    Optional<String> literal = lookup(input);
    if (literal.isPresent()) {
        return Optional.of(new VariationLookupResult.LiteralMatch(literal.get()));
    }
    ParsedTemplate bestTemplate = null;
    Map<String, String> bestFields = null;
    int bestLiteralCount = -1;

    for (var entry : canonicalToTemplates.entrySet()) {
        for (ParsedTemplate template : entry.getValue()) {
            Optional<Map<String, String>> result = TemplateMatcher.match(input, template);
            if (result.isPresent()) {
                int literalCount = TemplatePatternParser.countFixedWords(template.elements());
                if (literalCount > bestLiteralCount) {
                    bestTemplate = template;
                    bestFields = result.get();
                    bestLiteralCount = literalCount;
                }
            }
        }
    }
    if (bestTemplate != null) {
        return Optional.of(new VariationLookupResult.TemplateMatch(
            bestTemplate.canonical(), bestFields));
    }
    return Optional.empty();
}

@Override
public Set<String> allTemplates(String canonical) {
    List<ParsedTemplate> templates = canonicalToTemplates.get(canonical);
    if (templates == null) return Set.of();
    return templates.stream().map(ParsedTemplate::rawPattern).collect(Collectors.toSet());
}

@Override
public boolean removeTemplate(String canonical, String templatePattern) {
    List<ParsedTemplate> templates = canonicalToTemplates.get(canonical);
    if (templates == null) return false;
    boolean removed = templates.removeIf(t -> t.rawPattern().equals(templatePattern));
    if (removed) lastUpdated = Instant.now();
    return removed;
}
```

- [ ] **Step 4: Run tests to verify they pass**

Run: `./mvn test -pl variation-corpus -Dtest=InMemoryManagedVariationCorpusTest`
Expected: PASS (all existing + 6 new tests)

- [ ] **Step 5: Commit**

```bash
git add variation-corpus/src/main/java/io/casehub/platform/nlp/InMemoryManagedVariationCorpus.java
git add variation-corpus/src/test/java/io/casehub/platform/nlp/InMemoryManagedVariationCorpusTest.java
git commit -m "feat: implement template storage and matching in InMemoryManagedVariationCorpus

Refs #1141"
```

---

## Batch 4: Confirmation flow + collision detection

### Task 5: Add TemplateCollisionDetector and VariationTemplateRegisteredEvent

**Files:**
- Create: `variation-corpus/src/main/java/io/casehub/platform/nlp/TemplateCollisionDetector.java`
- Create: `template-registry-api/src/main/java/io/casehub/template/registry/VariationTemplateRegisteredEvent.java`
- Test: `variation-corpus/src/test/java/io/casehub/platform/nlp/TemplateCollisionDetectorTest.java`

**Interfaces:**
- Consumes: `VariationCorpusRegistry`, `ManagedVariationCorpus.allTemplates()`, `TemplatePatternParser`, `PatternElement`
- Produces: `TemplateCollisionDetector.detect(String namespace, String intentName, List<PatternElement> candidate, VariationCorpusRegistry registry) → List<TemplateCollision>`; `TemplateCollision(String collidingIntent, String collidingPattern)`; `VariationTemplateRegisteredEvent(namespace, intentName, templatePattern, fieldTypes)`

- [ ] **Step 1: Write failing tests**

```java
@Test
void noCollisionWhenNoTemplatesExist() {
    var registry = new DefaultVariationCorpusRegistry();
    var candidate = TemplatePatternParser.parse("transfer-funds",
        "Transfer {amount} to {target}",
        Map.of("amount", "MONEY", "target", "TEXT"));
    var collisions = TemplateCollisionDetector.detect(
        "banking", "transfer-funds", candidate.elements(), registry);
    assertTrue(collisions.isEmpty());
}

@Test
void detectsCollisionWithSameSkeleton() {
    var registry = new DefaultVariationCorpusRegistry();
    var corpus = new InMemoryManagedVariationCorpus();
    registry.register("banking", corpus);
    corpus.registerTemplate("send-money",
        "Transfer {amount} to {target}",
        Map.of("amount", "MONEY", "target", "TEXT"));

    var candidate = TemplatePatternParser.parse("wire-funds",
        "Transfer {sum} to {recipient}",
        Map.of("sum", "MONEY", "recipient", "TEXT"));

    var collisions = TemplateCollisionDetector.detect(
        "banking", "wire-funds", candidate.elements(), registry);
    assertEquals(1, collisions.size());
    assertEquals("send-money", collisions.get(0).collidingIntent());
}

@Test
void noCollisionForSameIntent() {
    var registry = new DefaultVariationCorpusRegistry();
    var corpus = new InMemoryManagedVariationCorpus();
    registry.register("banking", corpus);
    corpus.registerTemplate("transfer-funds",
        "Transfer {amount} to {target}",
        Map.of("amount", "MONEY", "target", "TEXT"));

    var candidate = TemplatePatternParser.parse("transfer-funds",
        "Transfer {sum} to {recipient}",
        Map.of("sum", "MONEY", "recipient", "TEXT"));

    var collisions = TemplateCollisionDetector.detect(
        "banking", "transfer-funds", candidate.elements(), registry);
    assertTrue(collisions.isEmpty());
}

@Test
void noCollisionWithDifferentSkeleton() {
    var registry = new DefaultVariationCorpusRegistry();
    var corpus = new InMemoryManagedVariationCorpus();
    registry.register("banking", corpus);
    corpus.registerTemplate("send-money",
        "Send {amount} to {target}",
        Map.of("amount", "MONEY", "target", "TEXT"));

    var candidate = TemplatePatternParser.parse("transfer-funds",
        "Transfer {amount} to {target}",
        Map.of("amount", "MONEY", "target", "TEXT"));

    var collisions = TemplateCollisionDetector.detect(
        "banking", "transfer-funds", candidate.elements(), registry);
    assertTrue(collisions.isEmpty());
}
```

- [ ] **Step 2: Run test to verify it fails**

Run: `./mvn test -pl variation-corpus -Dtest=TemplateCollisionDetectorTest -DfailIfNoTests=false`
Expected: compilation failure

- [ ] **Step 3: Create VariationTemplateRegisteredEvent**

```java
package io.casehub.template.registry;

import java.util.Map;
import java.util.Objects;

public record VariationTemplateRegisteredEvent(
    String namespace,
    String intentName,
    String templatePattern,
    Map<String, String> fieldTypes
) {
    public VariationTemplateRegisteredEvent {
        Objects.requireNonNull(namespace, "namespace");
        Objects.requireNonNull(intentName, "intentName");
        Objects.requireNonNull(templatePattern, "templatePattern");
        fieldTypes = fieldTypes != null ? Map.copyOf(fieldTypes) : Map.of();
    }
}
```

- [ ] **Step 4: Implement TemplateCollisionDetector**

```java
package io.casehub.platform.nlp;

import io.casehub.platform.api.nlp.ManagedVariationCorpus;
import io.casehub.platform.api.nlp.VariationCorpusRegistry;
import io.casehub.rule.language.api.variation.PatternElement;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;

public final class TemplateCollisionDetector {

    private TemplateCollisionDetector() {}

    public record TemplateCollision(String collidingIntent, String collidingPattern) {}

    public static List<TemplateCollision> detect(String namespace,
                                                  String intentName,
                                                  List<PatternElement> candidate,
                                                  VariationCorpusRegistry registry) {
        List<String> candidateSkeleton = extractSkeleton(candidate);
        List<TemplateCollision> collisions = new ArrayList<>();

        registry.resolve(namespace).ifPresent(corpus ->
            scanCorpus(corpus, intentName, candidateSkeleton, collisions));

        return List.copyOf(collisions);
    }

    private static void scanCorpus(ManagedVariationCorpus corpus,
                                    String intentName,
                                    List<String> candidateSkeleton,
                                    List<TemplateCollision> collisions) {
        for (String canonical : corpus.allCanonicals()) {
            if (canonical.equals(intentName)) continue;
            for (String pattern : corpus.allTemplates(canonical)) {
                ParsedTemplate existing = TemplatePatternParser.parse(
                    canonical, pattern, Map.of());
                List<String> existingSkeleton = extractSkeleton(existing.elements());
                if (candidateSkeleton.equals(existingSkeleton)) {
                    collisions.add(new TemplateCollision(canonical, pattern));
                }
            }
        }
    }

    private static List<String> extractSkeleton(List<PatternElement> elements) {
        List<String> skeleton = new ArrayList<>();
        for (PatternElement e : elements) {
            if (e instanceof PatternElement.Literal lit) {
                skeleton.add("L:" + lit.word().toLowerCase());
            } else if (e instanceof PatternElement.Slot) {
                skeleton.add("S");
            }
        }
        return skeleton;
    }
}
```

- [ ] **Step 5: Run tests to verify they pass**

Run: `./mvn test -pl variation-corpus -Dtest=TemplateCollisionDetectorTest`
Expected: PASS (4 tests)

- [ ] **Step 6: Commit**

```bash
git add variation-corpus/src/main/java/io/casehub/platform/nlp/TemplateCollisionDetector.java
git add template-registry-api/src/main/java/io/casehub/template/registry/VariationTemplateRegisteredEvent.java
git add variation-corpus/src/test/java/io/casehub/platform/nlp/TemplateCollisionDetectorTest.java
git commit -m "feat: add TemplateCollisionDetector and VariationTemplateRegisteredEvent

Refs #1141"
```

### Task 6: Add template derivation to TemplateBackedIntentFeedback

**Files:**
- Create: `intent-normaliser/src/main/java/io/casehub/platform/nlp/intent/VariableConstraintMapper.java`
- Modify: `intent-normaliser/src/main/java/io/casehub/platform/nlp/intent/TemplateBackedIntentFeedback.java`
- Modify: `intent-normaliser/src/main/java/io/casehub/platform/nlp/intent/IntentMetrics.java`
- Test: `intent-normaliser/src/test/java/io/casehub/platform/nlp/intent/VariableConstraintMapperTest.java`
- Test: `intent-normaliser/src/test/java/io/casehub/platform/nlp/intent/TemplateBackedIntentFeedbackTest.java` (extend existing)

**Interfaces:**
- Consumes: `TemplatePatternParser`, `TemplateCollisionDetector`, `VariationTemplateRegisteredEvent`, `VariableConstraint`, `TemplateSchema`, `UnifiedTemplateRegistry.schema()`
- Produces: `VariableConstraintMapper.toSlotTypeName(VariableConstraint) → String`; template derivation logic in `confirm()`; `IntentMetrics.recordTemplateRegistration(namespace)` counter

- [ ] **Step 1: Write failing tests for VariableConstraintMapper**

```java
@Test
void enumConstraintMapsToState() {
    var constraint = new VariableConstraint.EnumConstraint(
        Set.of("on", "off"), true, Map.of());
    assertEquals("STATE", VariableConstraintMapper.toSlotTypeName(constraint));
}

@Test
void stringConstraintWithSlotTypeMetadata() {
    var constraint = new VariableConstraint.StringConstraint(
        true, Map.of("slotType", "MONEY"));
    assertEquals("MONEY", VariableConstraintMapper.toSlotTypeName(constraint));
}

@Test
void stringConstraintWithoutMetadataDefaultsToAny() {
    var constraint = new VariableConstraint.StringConstraint(true, Map.of());
    assertEquals("ANY", VariableConstraintMapper.toSlotTypeName(constraint));
}
```

- [ ] **Step 2: Run test to verify it fails**

Run: `./mvn test -pl intent-normaliser -Dtest=VariableConstraintMapperTest -DfailIfNoTests=false`
Expected: compilation failure

- [ ] **Step 3: Implement VariableConstraintMapper**

```java
package io.casehub.platform.nlp.intent;

import io.casehub.yaml.core.resolver.VariableConstraint;

public final class VariableConstraintMapper {

    private VariableConstraintMapper() {}

    public static String toSlotTypeName(VariableConstraint constraint) {
        return switch (constraint) {
            case VariableConstraint.EnumConstraint e -> "STATE";
            case VariableConstraint.StringConstraint s -> {
                String slotType = s.metadata().get("slotType");
                yield slotType != null ? slotType : "ANY";
            }
        };
    }
}
```

- [ ] **Step 4: Run VariableConstraintMapper tests**

Run: `./mvn test -pl intent-normaliser -Dtest=VariableConstraintMapperTest`
Expected: PASS (3 tests)

- [ ] **Step 5: Add recordTemplateRegistration to IntentMetrics**

Add to `IntentMetrics.NamespaceCounters`:
```java
final AtomicLong templateRegistrations = new AtomicLong();
```

Add method:
```java
public void recordTemplateRegistration(String namespace) {
    countersFor(namespace).templateRegistrations.incrementAndGet();
}
```

Add to `snapshot()`: `"templateRegistrations", nc.templateRegistrations.get()`

- [ ] **Step 6: Write failing test for template derivation in confirm()**

Add to `TemplateBackedIntentFeedbackTest`:

```java
@Test
void confirmWithExtractedFieldsRegistersTemplate() {
    // Set up: schema with variables that have slotType metadata
    // Confirm with extractedFields populated
    // Verify: registerTemplate called on corpus with correct pattern
    // Verify: VariationTemplateRegisteredEvent fired
}
```

(Full test body depends on existing test infrastructure — the stub
corpus, schema setup, and event collectors already in the test file.)

- [ ] **Step 7: Implement template derivation in confirm()**

After the existing literal registration block in `confirm()`, add:

```java
if (!resolved.extractedFields().isEmpty()) {
    String templatePattern = deriveTemplate(originalText, resolved.extractedFields());
    List<PatternElement> elements = TemplatePatternParser.parse(
        intentName, templatePattern, Map.of()).elements();

    if (TemplatePatternParser.countFixedWords(elements) >= 2
        && !TemplatePatternParser.hasAdjacentUnconstrainedSlots(elements)) {

        Map<String, String> fieldTypes = resolveFieldTypes(namespace, intentName,
            resolved.extractedFields());

        List<TemplateCollisionDetector.TemplateCollision> collisions =
            TemplateCollisionDetector.detect(namespace, intentName,
                TemplatePatternParser.parse(intentName, templatePattern, fieldTypes).elements(),
                corpusRegistry);

        if (collisions.isEmpty()) {
            corpusRegistry.resolve(namespace).ifPresent(corpus -> {
                corpus.registerTemplate(intentName, templatePattern, fieldTypes);
                metrics.recordTemplateRegistration(namespace);
            });
            templateRegisteredEvent.fireAsync(new VariationTemplateRegisteredEvent(
                namespace, intentName, templatePattern, fieldTypes));
        }
    }
}
```

Add helper methods:

```java
private String deriveTemplate(String originalText, Map<String, String> fields) {
    // Sort by value length descending to avoid partial replacement
    List<Map.Entry<String, String>> sorted = fields.entrySet().stream()
        .sorted((a, b) -> Integer.compare(b.getValue().length(), a.getValue().length()))
        .toList();
    String result = originalText;
    for (var entry : sorted) {
        result = result.replace(entry.getValue(), "{" + entry.getKey() + "}");
    }
    return result;
}

private Map<String, String> resolveFieldTypes(String namespace, String intentName,
                                               Map<String, String> extractedFields) {
    Map<String, String> fieldTypes = new LinkedHashMap<>();
    templateRegistry.schema(namespace, intentName).ifPresent(schema -> {
        for (String fieldName : extractedFields.keySet()) {
            VariableConstraint constraint = schema.variables().get(fieldName);
            if (constraint != null) {
                fieldTypes.put(fieldName, VariableConstraintMapper.toSlotTypeName(constraint));
            } else {
                fieldTypes.put(fieldName, "ANY");
            }
        }
    });
    if (fieldTypes.isEmpty()) {
        extractedFields.keySet().forEach(k -> fieldTypes.put(k, "ANY"));
    }
    return fieldTypes;
}
```

Add `Event<VariationTemplateRegisteredEvent> templateRegisteredEvent` field and inject it.

- [ ] **Step 8: Run TemplateBackedIntentFeedback tests**

Run: `./mvn test -pl intent-normaliser -Dtest=TemplateBackedIntentFeedbackTest`
Expected: PASS (all existing + new tests)

- [ ] **Step 9: Commit**

```bash
git add intent-normaliser/src/main/java/io/casehub/platform/nlp/intent/VariableConstraintMapper.java
git add intent-normaliser/src/main/java/io/casehub/platform/nlp/intent/TemplateBackedIntentFeedback.java
git add intent-normaliser/src/main/java/io/casehub/platform/nlp/intent/IntentMetrics.java
git add intent-normaliser/src/test/java/io/casehub/platform/nlp/intent/VariableConstraintMapperTest.java
git add intent-normaliser/src/test/java/io/casehub/platform/nlp/intent/TemplateBackedIntentFeedbackTest.java
git commit -m "feat: derive and register parameterised templates from confirmed intents

Refs #1141"
```

---

## Batch 5: Resolution pipeline integration

### Task 7: Wire lookupWithTemplates into TemplateBackedIntentNormaliser

**Files:**
- Modify: `intent-normaliser/src/main/java/io/casehub/platform/nlp/intent/TemplateBackedIntentNormaliser.java`
- Test: `intent-normaliser/src/test/java/io/casehub/platform/nlp/intent/TemplateBackedIntentNormaliserTest.java` (extend existing)

**Interfaces:**
- Consumes: `VariationCorpusRegistry`, `VariationLookupResult.TemplateMatch`, `CalibrationStore`, `ConfidenceScore`
- Produces: modified `resolve()` that falls back to `lookupWithTemplates()` before returning `Unresolved` or `OutOfScope`

- [ ] **Step 1: Write failing test**

```java
@Test
void resolveFallsBackToTemplateVariation() {
    // Set up: registry returns Unmatched for text
    // Set up: variation corpus has a template that matches
    // Call resolve()
    // Assert: returns Resolved with extractedFields from template match
}

@Test
void resolvePrefersMechanicalOverTemplate() {
    // Set up: registry returns Matched for text
    // Set up: variation corpus also has a matching template
    // Call resolve()
    // Assert: returns Resolved from registry match (not from corpus template)
}

@Test
void resolveReturnsUnresolvedWhenNoTemplateMatches() {
    // Set up: registry returns NearMiss
    // Set up: no template matches in corpus
    // Call resolve()
    // Assert: returns Unresolved
}
```

- [ ] **Step 2: Run test to verify it fails**

Run: `./mvn test -pl intent-normaliser -Dtest=TemplateBackedIntentNormaliserTest#resolveFallsBackToTemplateVariation -DfailIfNoTests=false`
Expected: FAIL — no template lookup in resolve()

- [ ] **Step 3: Add VariationCorpusRegistry dependency to TemplateBackedIntentNormaliser**

Add a `VariationCorpusRegistry` field. Inject it. Update the existing
constructor and the test-visible constructor.

- [ ] **Step 4: Modify resolve() to fall back to template lookup**

In the switch on `TemplateMatch result`:

```java
case TemplateMatch.NearMiss n -> {
    // NEW: attempt template variation lookup before returning Unresolved
    var templateResult = attemptTemplateLookup(text, namespace, state);
    yield templateResult != null ? templateResult : new IntentResolution.Unresolved(text);
}
case TemplateMatch.Unmatched u -> {
    var templateResult = attemptTemplateLookup(text, namespace, state);
    yield templateResult != null ? templateResult
        : new IntentResolution.OutOfScope(text,
            "no matching intent in namespace '" + namespace + "'");
}
```

Add helper:

```java
private IntentResolution attemptTemplateLookup(String text, String namespace,
                                                CalibrationState state) {
    return corpusRegistry.resolve(namespace)
        .flatMap(corpus -> corpus.lookupWithTemplates(text))
        .filter(r -> r instanceof VariationLookupResult.TemplateMatch)
        .map(r -> {
            var tmatch = (VariationLookupResult.TemplateMatch) r;
            return new IntentResolution.Resolved(
                toIntent(tmatch.canonical(), namespace, tmatch.extractedFields().keySet()),
                ConfidenceScore.of(0.85, state.autoThreshold(), state.confirmThreshold()),
                tmatch.extractedFields());
        })
        .orElse(null);
}
```

- [ ] **Step 5: Run tests to verify they pass**

Run: `./mvn test -pl intent-normaliser -Dtest=TemplateBackedIntentNormaliserTest`
Expected: PASS (all existing + 3 new tests)

- [ ] **Step 6: Run full intent-normaliser test suite**

Run: `./mvn test -pl intent-normaliser`
Expected: all tests pass

- [ ] **Step 7: Commit**

```bash
git add intent-normaliser/src/main/java/io/casehub/platform/nlp/intent/TemplateBackedIntentNormaliser.java
git add intent-normaliser/src/test/java/io/casehub/platform/nlp/intent/TemplateBackedIntentNormaliserTest.java
git commit -m "feat: wire template variation lookup into resolution pipeline

Refs #1141"
```

---

## References

- `2026-12-14-parameterised-variation-templates-design.md` — design spec
- `VariationCorpus.java:21` — existing SPI
- `ManagedVariationCorpus.java:1` — managed extension
- `InMemoryManagedVariationCorpus.java:1` — existing implementation
- `TemplateBackedIntentFeedback.java:24` — confirmation flow
- `TemplateBackedIntentNormaliser.java:24` — resolution pipeline
- `PatternElement.java:1` — pattern vocabulary
- `SlotType.java:1` — slot type enum
- `VariableConstraint` — from yaml-core, used in TemplateSchema
- `CollisionDetector.java:1` — existing collision detection
- `IntentMetrics.java:1` — metrics
- `VariationCorpusRegistry.java:1` — corpus discovery
- GitHub #1141 — focal issue
- GitHub #613 — LLM-ParameterResolver
