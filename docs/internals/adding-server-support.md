# Adding Minecraft Server Version Support

**Audience:** BKCommonLib maintainers adding support for a new Minecraft server version.

This is the usual order for bringing up a new version, including Minecraft 26.4. Start with server initialization, then resolve templates, then address material and other test failures. Each stage depends on the preceding stages working; a version being listed as supported does not by itself mean it is compatible.

## Prerequisite

Build the target Spigot version locally using [Spigot BuildTools](https://www.spigotmc.org/wiki/buildtools/). This is a separate manual step for the maintainer. The build must make the matching Spigot server artifacts available in the local Maven repository: BKCommonLib uses the Spigot API to compile and the locally built server for tests. The Gradle build configures `mavenLocal()` for Spigot dependencies.

## 1. Register the version

Add the target Minecraft version to `supported_mc_versions` in [`TemplateResolver`](../../src/main/java/com/bergerkiller/templates/TemplateResolver.java). This list determines which server versions BKCommonLib recognizes as supported.

## 2. Update the build dependencies

In [`gradle/libs.versions.toml`](../../gradle/libs.versions.toml), update both `spigot-api` and `spigot-test` to the target version. The first selects the API used to compile BKCommonLib; the second selects the Spigot server used by tests.

`template-minecraft-version` is separate and less important for this step: it is used as the version variable when generating template handles, not to select the test server. It does not need to be updated merely to run tests against the new server.

If Gradle resolves the local Spigot artifact but cannot resolve a transitive dependency, check the exact missing coordinates and repository locations in the error. A new server can introduce Mojang-specific dependency versions that are not on Maven Central or Spigot's repository. [`build.gradle.kts`](../../build.gradle.kts) already includes [Mojang's library repository](https://libraries.minecraft.net/) for selected groups; verify where a missing artifact is published before extending the repository's content filter.

## 3. Initialize the test server

Run **only** `TemplateTest.testTestServerInitialized()` first:

```sh
./gradlew test --tests 'com.bergerkiller.bukkit.common.TemplateTest.testTestServerInitialized'
```

Repeat this test while fixing initialization failures until it passes. It calls `CommonBootstrap.initServer()` and verifies that the test Bukkit server was initialized; it is not a full compatibility test.

Test-server setup lives under [`com.bergerkiller.bukkit.common.server.test`](../../src/main/java/com/bergerkiller/bukkit/common/server/test/). Start with the latest version-specific `TestServerFactory` implementation and make the new version's patches there when practical. If the changes become too large, add a `TestServerFactory_<MC_VERSION>.java` and register it in the version-ordered `if`/`else if` chain in [`TestServerFactory`](../../src/main/java/com/bergerkiller/bukkit/common/server/test/TestServerFactory.java), before the older factory that would otherwise match. Keep older server versions working.

Initialization can succeed while logging missing template members. Those warnings are useful leads for the next stage; a passing initialization test does not mean all templates resolved.

## 4. Resolve all templates

Once the test server initializes, run:

```sh
./gradlew test --tests 'com.bergerkiller.bukkit.common.TemplateTest.testTemplate'
```

Fix the reported failures and repeat until the test passes. It loads generated template classes and forces their declarations to initialize, exposing missing or incompatible server types and members.

Most fixes belong in the [template sources](../../src/main/templates/com/bergerkiller/templates/), using version-specific declarations where necessary. Do not edit generated `*Handle.java` files directly; regenerate handles from the template sources when needed. Some server changes require fixes elsewhere, such as in [`internal/logic`](../../src/main/java/com/bergerkiller/bukkit/common/internal/logic/). Preserve compatibility with older versions rather than replacing their declarations unconditionally.

Diagnostic hints:

- Read the full test output, including the first missing-member warning and each `forceInitialization()` compilation error. A shared `#require` in [`global.txt`](../../src/main/templates/com/bergerkiller/templates/global/global.txt) can cause failures in several otherwise unrelated templates; fix the shared requirement rather than each caller.
- Compare the previous and new server source for the failing class and its callers. If the Spigot server source is available through the code MCP, check that the target version is present and search within its version directory. Use the actual method signatures and call sites to distinguish a rename from a behavior change.
- A class move or replacement may require a version-gated class remapping in [`CommonBootstrap`](../../src/main/java/com/bergerkiller/bukkit/common/internal/CommonBootstrap.java), as well as template changes. Prefer the newer server class path as BKCommonLib's canonical representation and remap it to the old path for versions below the change. An exception may be needed when renaming an exposed generated handle would break other projects; preserve the exposed type in that case. Check whether the replacement changes return values or nullability, and update wrappers and their documentation where necessary.
- Template initialization alone does not exercise every generated method. Packet constructors, SNBT parsing, item tooltip operations, and block sounds can initialize successfully but still fail or behave differently when invoked. Add focused behavioral tests for changed paths and preserve new packet fields when reading and writing them.
- Bytecode-generated helpers also need behavioral coverage. For example, entity serialization closes `ScopedProblemReporter`, whose collector methods changed in 26.4; test both empty and populated reporters rather than only checking that the class initializes.
- Some runtime-generated integrations are outside the templates. For example, [`SoundEffectParser`](../../src/main/java/com/bergerkiller/bukkit/common/cloud/parsers/SoundEffectParser.java) registers Brigadier argument and suggestion types directly; Minecraft 26.4 changed both to serializable wrappers. Compare vanilla command registrations as well as Cloud's Brigadier mapping behavior when updating this integration.
- Spigot tests do not cover Paper-specific declarations. On a Paper server, check the early `Loading BKCommonLib on ...` message identifies Paper correctly; an incorrect detection can select Spigot-only signatures and hooks. Paper can also change or remove Spigot configuration classes and alter its own world configuration constructor, so compare the Paper sources and test initialization there separately.

For template layout, generation, runtime resolution, and test-server bootstrap details, see [Templates and Runtime Resolution](templates.md).

## 5. Fix block data tests

Run all tests in [`BlockDataTest`](../../src/test/java/com/bergerkiller/bukkit/common/BlockDataTest.java):

```sh
./gradlew test --tests 'com.bergerkiller.bukkit.common.BlockDataTest'
```

New materials and related block changes commonly break these tests. Fix the relevant block data and material handling, then rerun the tests until they pass.

## 6. Run the remaining tests and update item migrations

Run the other tests, including the full suite:

```sh
./gradlew test
```

[`ItemMaterialTest.testItemStackDeserializationVersion()`](../../src/test/java/com/bergerkiller/bukkit/common/ItemMaterialTest.java) commonly fails for a new server version. It compares the running server's data version with the maximum supported by both item deserialization migrators. The failure reports the new server data version; use that value rather than guessing it from the Minecraft version.

Update the ordered registrations in both [`ItemStackDeserializerMigratorBukkit`](../../src/main/java/com/bergerkiller/bukkit/common/internal/logic/ItemStackDeserializerMigratorBukkit.java) and [`ItemStackDeserializerMigratorNBT`](../../src/main/java/com/bergerkiller/bukkit/common/internal/logic/ItemStackDeserializerMigratorNBT.java):

1. Replace the old trailing `setMaximumDataVersion(<old>)` with a trailing `register(<old>, ...)` for the transition from the new version back to the previously supported version. The registered number is the **output** data version after downgrading, not the new server's data version. Keep registrations ordered from old to new.
2. In the Bukkit migrator, compare the Bukkit `Material` enum between the previous and new versions. Add a migration check for newly added materials, following the existing material-set patterns; materials unavailable on the older server must not be treated as successfully migrated to it. Account for other serialization changes if the version requires them. Use `ConverterFunction.NO_CONVERSION` only when no conversion is needed.
3. Add the corresponding transition in the NBT migrator. This is generally `ConverterFunction.NO_CONVERSION`, but check for NBT-format changes. Recording the boundary also preserves the Minecraft-to-data-version mapping for future version-specific migrations.
4. Set `setMaximumDataVersion(<new>)` to the new server's data version in both migrators. The maximum is the newest input data version handled, whereas the new registration targets the previous version.

Rerun the failing test and the remaining suite after fixing the migrations. A passing maximum-version check only verifies that the migrators advertise support for the server's data version; it does not by itself prove every material or serialization conversion is correct.

To compare material enum names, inspect the previous and target Bukkit sources or the locally built Spigot API JARs. For example, `javap -classpath <spigot-api.jar> org.bukkit.Material` lists the enum constants; compare both versions and include every newly added name in the migration check. Also inspect serialization and NBT changes, rather than assuming a data-version bump is always sufficient.

Test the transition on the **previous** server version as well as the new one: the migrator only runs downgrade converters when the input data version is newer than the running server's. Check that an existing material downgrades and a newly introduced material is not falsely marked as supported. To run against the previous version, temporarily point both Spigot version catalog entries at it, then restore the target entries; the matching local server artifact must be available.

The full suite can modify tracked files: `ItemMaterialTest.generateIdToMaterialMappings()` updates [`id_to_material_mappings.dat`](../../src/main/resources/com/bergerkiller/bukkit/common/internal/resources/id_to_material_mappings.dat) for the running server when its mappings change. Inspect and retain the intended generated update, and review the working tree after running tests against either version. Test reports under `build/test-results/test/` contain failure messages and stack traces that Gradle's console summary may omit. Finally, a passing test-server suite is not a substitute for checking behavior on a live server.
