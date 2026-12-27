# Third-party components

The application uses Android platform APIs and in-project Java readers. There are no declared runtime libraries or activation keys. The previous libaums dependency has been removed. The Apache 2.0 text in the assets is retained as a historical notice.

Gradle, the Android Gradle plugin, the Android SDK and the CI image creation tools are build or test tools only. CI prints debugRuntimeClasspath for inspection. Images and host filesystem utilities are not included in the APK.
