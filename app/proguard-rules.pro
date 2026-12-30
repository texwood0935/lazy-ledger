# Keep Room entities, DAOs, enums, and domain models
-keep class com.lazyledger.app.data.local.** { *; }
-keep class com.lazyledger.app.data.model.** { *; }

# Keep Android Services, Workers, and Application entrypoints
-keep class com.lazyledger.app.LazyLedgerApplication { *; }
-keep class com.lazyledger.app.MainActivity { *; }
-keep class com.lazyledger.app.service.** { *; }
-keep class com.lazyledger.app.worker.** { *; }
