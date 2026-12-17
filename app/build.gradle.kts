plugins { id("com.android.application"); id("org.jetbrains.kotlin.android") }
android {
  namespace = "com.aminsambung.kamera"; compileSdk = 35
  defaultConfig { applicationId = "com.aminsambung.kamera"; minSdk = 29; targetSdk = 35; versionCode = 4; versionName = "2.2" }
  compileOptions { sourceCompatibility = JavaVersion.VERSION_17; targetCompatibility = JavaVersion.VERSION_17 }
  kotlinOptions { jvmTarget = "17" }
}
dependencies {
  val cx = "1.4.1"
  listOf("core","camera2","lifecycle","video","view","extensions").forEach { implementation("androidx.camera:camera-$it:$cx") }
  implementation("androidx.activity:activity-ktx:1.9.3")
}
