# Pinned packaging dependencies

Vendored unchanged to avoid Maven Central HTTP 429 failures in CI. SHA-256
verification remains mandatory through `../check-tools.py`.

- `dexlib.jar`: org.smali:dexlib2:2.5.2, BSD 3-Clause.
  Source: https://github.com/JesusFreke/smali/tree/v2.5.2
  Artifact: https://repo.maven.apache.org/maven2/org/smali/dexlib2/2.5.2/dexlib2-2.5.2.jar
- `guava.jar`: com.google.guava:guava:27.1-android, Apache 2.0.
  Source: https://github.com/google/guava/tree/v27.1
  Artifact: https://repo.maven.apache.org/maven2/com/google/guava/guava/27.1-android/guava-27.1-android.jar

These are build-time tools and are not included in the delivered APK.
