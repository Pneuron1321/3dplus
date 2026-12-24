// Экран моста на столе (24.12): главное окно целиком — настоящей разметкой Android (Robolectric, SDK 34) при разной ширине окна;
// кнопки нажимаются по-настоящему, картинка — PNG. Так нашли стрелки «вернуть край», уезжавшие за край узкого окна.
// Запуск — zapusk.sh (сам скачает движок и несколько классов androidx.test из их репозитория).
plugins { kotlin("jvm") version "2.0.21" }
repositories { maven("https://maven-central.storage-download.googleapis.com/maven2/"); mavenCentral() }
val androidJar = System.getenv("ANDROID_JAR") ?: error("ANDROID_JAR — android.jar API 34")
val rab = System.getenv("EKRAN_PAPKA") ?: error("EKRAN_PAPKA — рабочая папка (движок, картинки)")
sourceSets {
    main { kotlin.srcDir("../app/src/main/kotlin"); kotlin.srcDir("../proba-maket/stubs") }
    test { kotlin.srcDir("src/test/kotlin"); java.srcDir("$rab/java") }
}
dependencies {
    compileOnly(files(androidJar))
    implementation("io.github.jaredmdobson:concentus:1.0.2")
    testCompileOnly(files(androidJar)); testRuntimeOnly(files(androidJar))
    testImplementation("junit:junit:4.13.2")
    testImplementation("org.robolectric:robolectric:4.14.1") { exclude(group = "androidx.test"); exclude(group = "androidx.test.espresso") }
}
kotlin { jvmToolchain(21) }
layout.buildDirectory.set(file("$rab/build"))
tasks.test {
    maxHeapSize = "3g"
    systemProperty("robolectric.offline", "true")
    systemProperty("robolectric.dependency.dir", "$rab/deps")
    systemProperty("ekran.out", "$rab/out")
    jvmArgs("--add-opens=java.base/java.lang=ALL-UNNAMED", "--add-opens=java.base/java.io=ALL-UNNAMED")
    outputs.upToDateWhen { false }
}
