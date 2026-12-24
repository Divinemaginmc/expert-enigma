import com.google.protobuf.gradle.*

plugins {
    alias(libs.plugins.protobuf)
    alias(libs.plugins.kotlin.jvm)
    alias(libs.plugins.kotlin.serialization)
    // Sandbox path-contract tests live in testFixtures; app's AndroidSandbox runs the same suite
    `java-test-fixtures`
}

kotlin {
    jvmToolchain(17)
}

val traceSchemas by configurations.creating { isTransitive = false }
val extractTraceSchemas by tasks.registering(Sync::class) {
    from({ zipTree(traceSchemas.singleFile) }) {
        include("opentelemetry/proto/common/v1/common.proto", "opentelemetry/proto/resource/v1/resource.proto",
            "opentelemetry/proto/trace/v1/trace.proto", "opentelemetry/proto/collector/trace/v1/trace_service.proto")
    }
    into(layout.buildDirectory.dir("trace-schemas"))
}
sourceSets.main { proto.srcDir(extractTraceSchemas) }
protobuf {
    protoc { artifact = "com.google.protobuf:protoc:${libs.versions.protobuf.get()}" }
    generateProtoTasks {
        all().configureEach { builtins { named("java") { option("lite") } } }
    }
}

dependencies {
    implementation(libs.protobuf.lite)
    traceSchemas(libs.otel.proto)
    implementation(libs.okhttp)
    implementation(libs.kotlinx.serialization.json)
    implementation(libs.kotlinx.coroutines.core)
    implementation(libs.commons.compress)
    // Parses the YAML in a SKILL.md header when importing skills from elsewhere (block text, nested metadata, multi-line lists)
    implementation(libs.snakeyaml.engine)
    // Turns HTML into readable text when web_fetch fetches a page directly (title, body, links)
    implementation(libs.jsoup)
    testImplementation(libs.junit)
    testImplementation(libs.okhttp.mockwebserver)
    testImplementation(libs.kotlinx.coroutines.test)
    // TLS 1.3 and exported keys in tests: a TLS implementation shared with the Android platform, on the test classpath only
    testImplementation(libs.conscrypt.openjdk.uber)
    testFixturesImplementation(libs.junit)
    // Mini-app storage uses sqlite-jdbc on the JVM instead of Android's SQLite; JdbcSqlDb lives in testFixtures so app tests can use it too
    testImplementation(libs.sqlite.jdbc)
    testFixturesImplementation(libs.sqlite.jdbc)
    // Sample mini-apps (MiniAppSamples) take their lists and UI from the example JSON of built-in skills; the same library core uses
    testFixturesImplementation(libs.kotlinx.serialization.json)
}

// The runtime cannot list resource directories: at build time the headers of knowledge/apps, knowledge/sites and skills are scanned, validated, and baked into an index resource; invalid input fails the build
val knowledgeIndex by tasks.registering(JavaExec::class) {
    val resources = file("src/main/resources")
    val out = layout.buildDirectory.dir("generated/knowledge-index")
    inputs.dir(resources.resolve("knowledge")).withPropertyName("knowledge")
    inputs.dir(resources.resolve("skills")).withPropertyName("skills")
    outputs.dir(out)
    classpath = sourceSets.main.get().output.classesDirs + configurations.runtimeClasspath.get()
    mainClass.set("com.wangzan101.vexia_zovex.core.learn.knowledge.KnowledgeIndex")
    argumentProviders.add(CommandLineArgumentProvider {
        listOf(resources.absolutePath, out.get().file("knowledge/index.json").asFile.absolutePath)
    })
}
sourceSets.main { resources.srcDir(knowledgeIndex) }

// The changeable lists in README (built-in knowledge, provider presets) are regenerated from source; see ReadmeSections in testFixtures, and ReadmeSectionsTest keeps the two in sync
val updateReadme by tasks.registering(JavaExec::class) {
    group = "documentation"
    description = "Regenerate the blocks between generated markers in README.md"
    classpath = sourceSets["testFixtures"].runtimeClasspath
    mainClass.set("com.wangzan101.vexia_zovex.core.docs.ReadmeSections")
    args(rootProject.projectDir.absolutePath)
    outputs.upToDateWhen { false }
}

// Runs a real "Sign in with ChatGPT" flow against OpenAI on the desktop (sign-in, listing models, Responses, tool calls, token refresh); see docs/dev/chatgpt-signin-check.md.
// Separate source set: not part of the core artifact and not part of app
val chatgptCheck by sourceSets.creating {
    compileClasspath += sourceSets.main.get().output
    runtimeClasspath += sourceSets.main.get().output
}
configurations[chatgptCheck.implementationConfigurationName].extendsFrom(configurations.implementation.get())
configurations[chatgptCheck.runtimeOnlyConfigurationName].extendsFrom(configurations.runtimeOnly.get())

val chatgptSignInCheck by tasks.registering(JavaExec::class) {
    group = "verification"
    description = "Exercise the app's ChatGPT sign-in code against OpenAI; -Ptimeout=<seconds> -Pmodel=<slug> -Pkeep"
    classpath = chatgptCheck.runtimeClasspath
    mainClass.set("com.wangzan101.vexia_zovex.core.model.chatgpt.check.ChatGptSignInCheckKt")
    args(listOfNotNull(
        providers.gradleProperty("timeout").orNull?.let { "--timeout=$it" },
        providers.gradleProperty("model").orNull?.let { "--model=$it" },
        if (providers.gradleProperty("keep").isPresent) "--keep" else null,
    ))
    outputs.upToDateWhen { false }
}

// Tests that read repository files outside core (docs, README, app sources and resources, the eval task set).
// Kept as their own task with these inputs so changing only app or docs leaves the rest of core's tests UP-TO-DATE; ./gradlew :core:test still runs everything via test.
val repoTestClasses = listOf(
    "**/core/DocsConsistencyTest*",
    "**/core/RepoRulesTest*",
    "**/docs/ReadmeSectionsTest*",
    "**/docs/UiPagesDocumentedTest*",
    "**/capability/PackageDependencyTest*",
    "**/action/SingleEntryTest*",
    "**/prompt/RegexPortabilityTest*",
    "**/general/MemoryRequestsTest*",
    "**/eval/TaskSetTest*",
    "**/eval/RescoreEvalRun*",
)

val repoTest by tasks.registering(Test::class) {
    group = "verification"
    description = "Consistency tests over repository docs, README, app sources and the eval task set"
    testClassesDirs = sourceSets.test.get().output.classesDirs
    // testFixtures puts core's jar ahead of the test classpath; directory-first ordering lets directory-reading tests find their files
    classpath = sourceSets.main.get().output + sourceSets.test.get().runtimeClasspath
    include(repoTestClasses)
    // TaskSetTest reads the eval task set at the repository root
    inputs.dir(rootProject.file("eval")).withPropertyName("evalTasks")
    // DocsConsistencyTest and UiPagesDocumentedTest read the repository docs (README.md and everything under docs/) and check them against app sources and the catalogs; re-run when docs or app sources change
    inputs.files(rootProject.file("README.md"), rootProject.file("tools/sandbox/README.md")).withPropertyName("docsFiles")
    inputs.dir(rootProject.file("docs")).withPropertyName("docsDir")
    inputs.dir(rootProject.file("app/src")).withPropertyName("appSources")
    // RepoRulesTest also reads core sources, the app namespace, third-party notices, companion and tools directories, and the git-tracked file list
    inputs.dir(file("src/main/kotlin")).withPropertyName("coreSources")
    inputs.file(rootProject.file("app/build.gradle.kts")).withPropertyName("appBuildScript")
    inputs.dir(rootProject.file("licenses")).withPropertyName("licenses")
    inputs.files(fileTree(rootProject.projectDir) { include("companions/**", "tools/**", "plugins/**"); exclude("**/build/**", "**/node_modules/**", "**/__pycache__/**") })
        .withPropertyName("otherSources")
    rootProject.file(".git/index").takeIf { it.isFile }?.let { inputs.file(it).withPropertyName("gitIndex") }
    // updateReadme rewrites README first; tests in the same build must read the rewritten copy
    mustRunAfter(updateReadme)
}

tasks.test {
    // The cross-language CLI contract runs explicitly in cliTest; pure JVM tests do not require Python on the machine.
    exclude("**/RemoteCliContractTest*")
    // The real-gateway cross-language tests run explicitly; plain JVM tests do not require Go.
    exclude("**/RelayGatewayIntegrationTest*")
    // Tests that read repository files belong to repoTest (see above)
    exclude(repoTestClasses)
    dependsOn(repoTest)
    // testFixtures puts core's jar ahead of the test classpath; directory-first ordering lets directory-reading tests find their files
    classpath = sourceSets.main.get().output + classpath
    // updateReadme rewrites README first; tests in the same build must read the rewritten copy
    mustRunAfter(updateReadme)
    // Golden message sequences for loop scenarios; regenerate with -PupdateSnapshots (see LoopSnapshot)
    systemProperty("vexia_zovex.snapshotDir", file("src/test/resources/loop-snapshots").absolutePath)
    // Golden prompt surface (system prompt, tool definitions, feedback copy); regenerate the same way with -PupdateSnapshots (see PromptSurface)
    systemProperty("vexia_zovex.promptSurfaceDir", file("src/test/resources/prompt-surface").absolutePath)
    val updateSnapshots = project.hasProperty("updateSnapshots")
    inputs.property("updateSnapshots", updateSnapshots)
    if (updateSnapshots) {
        systemProperty("vexia_zovex.updateSnapshots", "true")
        outputs.upToDateWhen { false }
    }
}

val relayGatewayBinary = tasks.register<Exec>("relayGatewayBinary") {
    group = "verification"
    description = "Build the self-hosted remote MCP gateway used by the cross-language integration tests"
    val output = layout.buildDirectory.file("relay-check/vexia_zovex-relay")
    workingDir(rootProject.file("companions/relay"))
    inputs.files(fileTree(rootProject.file("companions/relay")) { include("*.go", "go.mod", "go.sum", "web/**") })
    outputs.file(output)
    environment("GOCACHE", rootProject.layout.buildDirectory.dir("go-cache").get().asFile.absolutePath)
    doFirst { output.get().asFile.parentFile.mkdirs() }
    commandLine("go", "build", "-trimpath", "-o", output.get().asFile.absolutePath, ".")
}

tasks.register<Test>("relayTest") {
    group = "verification"
    description = "Real Go gateway plus the Kotlin phone tunnel, verifying the remote CLI / MCP path end to end"
    dependsOn(relayGatewayBinary)
    inputs.file(layout.buildDirectory.file("relay-check/vexia_zovex-relay")).withPropertyName("relayGatewayBinary")
    testClassesDirs = sourceSets.test.get().output.classesDirs
    classpath = sourceSets.test.get().runtimeClasspath
    include("**/RelayGatewayIntegrationTest*")
    systemProperty("vexia_zovex.relayBinary", layout.buildDirectory.file("relay-check/vexia_zovex-relay").get().asFile.absolutePath)
}

val cliContractTest by tasks.registering(Test::class) {
    group = "verification"
    description = "Real Python CLI against the Kotlin task API, checking that only /api/v1 is used"
    testClassesDirs = sourceSets.test.get().output.classesDirs
    classpath = sourceSets.main.get().output + sourceSets.test.get().runtimeClasspath
    include("**/RemoteCliContractTest*")
    inputs.dir(rootProject.file("companions/vexia_zovex/scripts"))
    inputs.dir(rootProject.file("companions/vexia_zovex-feishu/src"))
    systemProperty("vexia_zovex.python", providers.gradleProperty("vexia_zovexPython").getOrElse("python3"))
}

// Needs Python 3.10+; not wired into check. Run explicitly with ./gradlew :core:cliTest when needed
val cliTest by tasks.registering(Exec::class) {
    group = "verification"
    description = "CLI process, fake ADB, standalone Skill and real HTTP contract tests (Python 3.10+)"
    dependsOn(cliContractTest)
    workingDir(rootProject.projectDir)
    commandLine(providers.gradleProperty("vexia_zovexPython").getOrElse("python3"), "-m", "unittest", "discover", "-s", "companions/vexia_zovex/tests", "-v")
}
