plugins {
    id("java-library")
    id("maven-publish")
    /* https://github.com/bergerhealer/gradle-simd-plugin */
    id("com.bergerkiller.gradle.simd") version "1.0.1"
    alias(libs.plugins.mountiplex)
    alias(libs.plugins.shadow)
}

val buildNumber = System.getenv("BUILD_NUMBER") ?: "NO-CI"

repositories {
    mavenCentral()
    maven("https://hub.spigotmc.org/nexus/content/groups/public/")

    // Mojang-specific versions of dependencies used by the Spigot test server
    maven("https://libraries.minecraft.net/") {
        content {
            includeGroup("at.yawk.lz4")
            includeGroup("net.java.dev.jna")
        }
    }

    // Repo for TeamBergerhealer plugins, modules and several of its (soft) dependencies. Also used for:
    // - Milkbowl Vault
    // - Comphenix ProtocolLib
    // - Myles ViaVersion
    maven("https://ci.mg-dev.eu/plugin/repository/everything/")

    // Used for cloud-minecraft snapshots. Can be dropped once a release is out
    maven {
        url = uri("https://central.sonatype.com/repository/maven-snapshots/")
        content {
            includeGroup("org.incendo")
        }
    }

    // Used to access a server JAR for testing
    // TODO Use Paperclip instead
    mavenLocal {
        content {
            includeGroup("org.spigotmc")
            includeGroup("com.mojang")
            includeGroup("com.bergerkiller.mountiplex")
        }
    }
}

// Configuration for shaded dependencies which should not be added to the published Maven .pom
val shadedImplementation = configurations.create("shadedImplementation")
configurations {
    compileOnly {
        extendsFrom(shadedImplementation)
    }
    testImplementation {
        extendsFrom(shadedImplementation)
    }
}

// Configuration for shaded dependencies that should also be added to the public Maven .pom (api)
val shadedApi = configurations.create("shadedApi")
configurations {
    api {
        extendsFrom(shadedApi)
    }
}

dependencies {
    //
    // Server dependencies
    //

    // Spigot API includes the Bukkit API and is what plugins generally use
    compileOnly(libs.spigot.api)
    // We also depend on netty for the network logic, which is available in public repo
    compileOnly(libs.netty.all)
    // Log4j that is used inside the server
    compileOnly(libs.log4j.api)
    compileOnly(libs.log4j.core)
    implementation(libs.asm)

    //
    // Publish a BKCommonLib-bom that tells projects using this library what versions of cloud to bring in
    // These still require remapping done by the user, but having the version makes it easier for them to stay up to date
    // This now allows specifying the cloud library without specifying a version
    //

    api(platform(project(":BKCommonLib-bom")))
    shadedImplementation(platform(project(":BKCommonLib-bom")))

    //
    // Dependencies shaded into the library
    //

    // Mountiplex is included in BKCommonLib at the same package
    shadedApi(libs.mountiplex)
    // Region change tracker is included in BKCommonLib for the region block change event
    shadedApi(libs.regionchangetracker)
    // Region flag tracker is included in BKCommonLib to allow other plugins to store region flags with WorldGuard
    // We only expose the api to other plugins, but use the full core implementation ourselves for initialization.
    shadedApi(libs.regionflagtracker.api)
    shadedImplementation(libs.regionflagtracker.core)
    // SoftDependency lib is included in BKCommonLib for its handy API
    shadedApi(libs.softdependency)
    // GSON isn't available in spigot versions prior to 1.8.1, shade it in order to keep 1.8 compatibility
    shadedImplementation(libs.gson)
    // Color conversion helper library, https://github.com/bergerhealer/BKCommonLib-ColorConversionHelper
    shadedApi(libs.colorconversionhelper)

    //
    // Optional provided dependencies that BKCommonLib can talk with
    //

    // ViaVersion API
    compileOnly(libs.viaversion)
    // Vault hook for special permissions handling
    compileOnly(libs.vault) {
        exclude("org.bukkit", "bukkit")
    }
    compileOnly(libs.luckperms)
    // ProtocolLib hook for protocol handling
    compileOnly(libs.protocollib)

    //
    // Cloud command framework
    // Is relocated - requires appropriate relocation in plugins using it
    // Versions are part of BKCommonLib-bom and are made available automatically
    //

    // Required for interpreting the annotations that Cloud's implementation uses
    // Brigadier is only needed internally by Cloud's implementation and should not be
    // exported as a dependency in the generated Maven POM. Use the shadedImplementation
    // configuration so it's available for shading but not added to published POMs.
    shadedImplementation(libs.brigadier)

    shadedImplementation("org.incendo:cloud-paper")
    shadedImplementation("org.incendo:cloud-annotations")
    shadedImplementation("org.incendo:cloud-minecraft-extras")
    shadedImplementation(libs.commodore) {
        isTransitive = false
    }
    shadedImplementation(libs.adventure.api)
    shadedImplementation(libs.adventure.platform.bukkit)

    //
    // Test dependencies
    //

    testImplementation(libs.spigot)
    testImplementation(libs.mockito.core)
    testImplementation(libs.junit)
}

simd {
    sourceDir.set(layout.projectDirectory.dir("src/simd/java"));
}

java {
    withJavadocJar()
    withSourcesJar()
}

publishing {
    repositories {
        maven("https://ci.mg-dev.eu/plugin/repository/everything") {
            name = "MGDev"
            credentials(PasswordCredentials::class)
            authentication {
                create<BasicAuthentication>("basic")
            }
        }
    }

    publications {
        create<MavenPublication>("maven") {
            from(components["java"])
        }
    }
}

mountiplex {
    generateTemplateHandles()
    remapAnnotationStrings()
}

tasks {
    generateTemplateHandles {
        source.set("com/bergerkiller/templates/init.txt")
        target.set("com/bergerkiller/generated")
        variables.put("version", libs.versions.template.minecraft.version);
    }

    assemble {
        dependsOn(shadowJar)
    }

    withType<JavaCompile>().configureEach {
        sourceCompatibility = "1.8"
        targetCompatibility = "1.8"
    }

    withType<Test>().configureEach {
        testLogging {
            showStandardStreams = true
        }

        // Used to preload classes under test
        systemProperty("main.classes.dir", sourceSets["main"].output.classesDirs.asPath)

        // Uncomment to enable SIMD optimizations, to test performance of color conversion
        // jvmArgs("--add-modules", "jdk.incubator.vector");
    }

    // This keeps calling testPreloadTemplatesDeadlock in new instances until it fails
    // We use this to identify class loading deadlocks
    register("testPreloadTemplatesDeadlock") {
        doLast {
            while (true) {
                // Choose the correct wrapper executable for the host OS (Windows uses gradlew.bat)
                val wrapper = if (System.getProperty("os.name").lowercase().contains("win")) "gradlew.bat" else "./gradlew"

                // Use a plain JVM ProcessBuilder to run the wrapper instead of Gradle's `exec` helper.
                // This avoids unresolved reference issues caused by receiver/DSL changes in Gradle/Kotlin DSL.
                val proc = ProcessBuilder(listOf(
                    wrapper,
                    "test",
                    "--tests",
                    "com.bergerkiller.bukkit.common.TemplateTest.testPreloadTemplatesDeadlock",
                    "--rerun-tasks"
                ))
                    .directory(project.rootDir)
                    .inheritIO()
                    .start()

                proc.waitFor()
            }
        }
    }

    javadoc {
        options.encoding = "UTF-8"
        isFailOnError = true
        (options as StandardJavadocDocletOptions).addStringOption("Xdoclint:all,-missing", "-quiet")
    }

    processResources {
        inputs.property("version", version)
        inputs.property("build", buildNumber)
        from("src/main/templates")
        filesMatching(listOf("plugin.yml", "paper-plugin.yml")) {
            expand(
                "version" to version,
                "build" to buildNumber,
                "url" to "https://github.com/bergerhealer/BKCommonLib",
                "authors" to "bergerkiller, lenis0012, timstans, bubba1234119, KamikazePlatypus, mg_1999, Friwi"
            )
        }
    }

    shadowJar {
        configurations = listOf(shadedImplementation, shadedApi)

        val prefix = "com.bergerkiller.bukkit.common.dep"
        relocate("com.google.gson", "$prefix.gson")

        // Cloud command framework and its dependencies
        relocate("org.incendo.cloud", "$prefix.cloud")
        relocate("io.leangen.geantyref", "$prefix.typetoken")
        relocate("me.lucko.commodore", "$prefix.me.lucko.commodore")
        relocate("net.kyori", "$prefix.net.kyori")

        // Mountiplex and its dependencies
        val mountiplexPrefix = "com.bergerkiller.mountiplex.dep"
        relocate("org.objectweb.asm", "$mountiplexPrefix.org.objectweb.asm")
        relocate("org.objenesis", "$mountiplexPrefix.org.objenesis")
        relocate("javassist", "$mountiplexPrefix.javassist")

        dependencies {
            exclude(dependency("org.apiguardian:apiguardian-api"))
            exclude(dependency("org.checkerframework:checker-qual"))
        }

        mergeServiceFiles()

        destinationDirectory.set(layout.buildDirectory)
        archiveFileName.set("${project.name}-${project.version}-$buildNumber.jar")

        isPreserveFileTimestamps = false
        isReproducibleFileOrder = true
    }
}
