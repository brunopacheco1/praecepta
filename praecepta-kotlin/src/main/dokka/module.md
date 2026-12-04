# Module praecepta-kotlin

A Kotlin DSL for building Praecepta engines in code, over the engine's builder (`PraeceptaEngine.builder()`): it adds
no behaviour to the engine.

```kotlin
val engine = praeceptaEngine<Customer, String> {
    hitPolicy = HitPolicy.FIRST
    input("country") { it.country }
    numberInput("age") { it.age }
    rule {
        "country" eq "PT"
        "age" between 18..65
        output("tier", "gold")
    }
    rule { output("tier", "standard") }
    output { it["tier"] ?: "none" }
}
```

A rule's cells are FEEL unary tests, as the engine reads them; the functions of `FeelTests` write them from Kotlin
values, quoting and escaping strings.

# Package io.github.brunopacheco1.praecepta.kotlin

`praeceptaEngine { }` and its scopes: `EngineScope` for the engine's settings, `RuleScope` for a rule's cells and
outputs, and `FeelTests` and `Feel` for the FEEL text of cells and outputs.
