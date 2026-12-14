plugins { id("com.google.devtools.ksp") }
dependencies {
    api(project(":core"))
    api("androidx.room:room-runtime:2.7.2")
    implementation("androidx.room:room-ktx:2.7.2")
    api("org.jetbrains.kotlinx:kotlinx-coroutines-android:1.10.2")
    add("ksp", "androidx.room:room-compiler:2.7.2")
}
