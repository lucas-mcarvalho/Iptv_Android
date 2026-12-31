import java.util.Properties

plugins {
    id("com.android.library")
    id("org.jetbrains.kotlin.android")
    id("org.jetbrains.kotlin.plugin.compose")
    id("com.google.devtools.ksp")
}

// listas e chave do TMDB que já vêm no APK (lists.properties fica fora do git)
val lists = Properties().apply {
    // -Plistas=outro.properties: outro arquivo de listas (ex.: o do celular)
    val f = rootProject.file(rootProject.findProperty("listas") ?: "lists.properties")
    // -Ppublica: APK para a release do GitHub, sem as listas e chaves pessoais
    if (f.exists() && !rootProject.hasProperty("publica")) f.reader(Charsets.UTF_8).use { load(it) }
}
fun esc(s: String) = s.replace("\\", "\\\\").replace("\"", "\\\"")
val builtinLists = (1..20).mapNotNull { n ->
    val url = lists.getProperty("list.$n.url")?.trim().orEmpty()
    val kinds = lists.getProperty("list.$n.content")?.trim()?.uppercase()?.ifEmpty { null } ?: "ALL"
    if (url.isEmpty()) null else (lists.getProperty("list.$n.name")?.trim()?.ifEmpty { null } ?: "Lista $n") + "\t" + url + "\t" + kinds
}.joinToString("\n")

android {
    namespace = "com.streamhub.iptv.core"
    compileSdk = 35
    defaultConfig {
        minSdk = 24
        consumerProguardFiles("consumer-rules.pro")
        buildConfigField("String", "BUILTIN_LISTS", "\"${esc(builtinLists).replace("\n", "\\n").replace("\t", "\\t")}\"")
        buildConfigField("String", "EPG_URL", "\"${esc(lists.getProperty("epg.url")?.trim().orEmpty())}\"")
        buildConfigField("String", "UPDATE_REPO", "\"lucas-mcarvalho/Iptv_Android\"")
        buildConfigField("String", "TMDB_KEY", "\"${esc(lists.getProperty("tmdb.key")?.trim().orEmpty())}\"")
    }
    buildFeatures {
        compose = true
        buildConfig = true
    }
    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }
    kotlinOptions { jvmTarget = "17" }
}

ksp { arg("room.schemaLocation", "$projectDir/schemas") }

dependencies {
    val composeBom = platform("androidx.compose:compose-bom:2024.12.01")
    api(composeBom)
    api("androidx.compose.ui:ui")
    api("androidx.compose.material3:material3")
    api("androidx.compose.material:material-icons-extended")
    api("androidx.activity:activity-compose:1.9.3")
    api("androidx.core:core-ktx:1.15.0")
    implementation("androidx.compose.ui:ui-tooling-preview")
    implementation("androidx.lifecycle:lifecycle-viewmodel-compose:2.8.7")
    implementation("androidx.lifecycle:lifecycle-runtime-compose:2.8.7")
    implementation("androidx.navigation:navigation-compose:2.8.5")

    implementation("androidx.room:room-runtime:2.6.1")
    implementation("androidx.room:room-ktx:2.6.1")
    implementation("androidx.room:room-paging:2.6.1")
    ksp("androidx.room:room-compiler:2.6.1")
    implementation("androidx.paging:paging-compose:3.3.5")

    implementation("androidx.media3:media3-exoplayer:1.5.1")
    implementation("androidx.media3:media3-exoplayer-hls:1.5.1")
    implementation("androidx.media3:media3-datasource-okhttp:1.5.1")
    implementation("androidx.media3:media3-ui:1.5.1")

    implementation("com.squareup.okhttp3:okhttp:4.12.0")
    implementation("io.coil-kt:coil-compose:2.7.0")

    testImplementation("junit:junit:4.13.2")
    testImplementation("org.json:json:20240303") // no Android ele vem do sistema
}
