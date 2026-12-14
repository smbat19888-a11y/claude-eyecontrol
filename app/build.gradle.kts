plugins { id("com.android.application"); id("org.jetbrains.kotlin.android") }
android {
    namespace = "com.eye.ctl"
    compileSdk = 34
    // ключ подписи не хранится в репозитории: сборка берёт его из секретов GitHub (KEYSTORE_PATH / KEYSTORE_PASSWORD).
    // Без них собирается обычным отладочным ключом, поэтому проект спокойно собирают и форки.
    signingConfigs { getByName("debug") { System.getenv("KEYSTORE_PATH")?.let { path ->
        storeFile = file(path); storeType = "pkcs12"; keyAlias = "eye"
        storePassword = System.getenv("KEYSTORE_PASSWORD"); keyPassword = System.getenv("KEYSTORE_PASSWORD") } } }
    defaultConfig { applicationId = "com.eye.ctl"; minSdk = 26; targetSdk = 34; versionCode = 10; versionName = "1.0" }
    compileOptions { sourceCompatibility = JavaVersion.VERSION_17; targetCompatibility = JavaVersion.VERSION_17 }
    kotlinOptions { jvmTarget = "17" }
    androidResources { noCompress += "task" }
}
dependencies {
    val cam = "1.3.4"
    implementation("androidx.camera:camera-camera2:$cam")
    implementation("androidx.camera:camera-lifecycle:$cam")
    implementation("androidx.lifecycle:lifecycle-service:2.8.4")
    implementation("com.google.mediapipe:tasks-vision:0.10.14")
}
