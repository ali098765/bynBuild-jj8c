import os
import re

for candidate in [
    "android/settings.gradle",
    "android/settings.gradle.kts",
    "android/build.gradle",
    "android/build.gradle.kts",
]:
    if not os.path.exists(candidate):
        continue
    with open(candidate, "r", encoding="utf-8") as f:
        text = f.read()

    text = re.sub(r'(id\s+["\']com\.android\.application["\']\s+version\s+["\'])[^"\']+(["\'])', r'\g<1>8.5.2\2', text)
    text = re.sub(r'(id\s+["\']com\.android\.library["\']\s+version\s+["\'])[^"\']+(["\'])', r'\g<1>8.5.2\2', text)
    text = re.sub(r'(com\.android\.tools\.build:gradle:)[^\s"\']+', r'\g<1>8.5.2', text)

    if "mavenCentral()" not in text and "buildscript" in text:
        text = text.replace("google()", "google()\n        mavenCentral()")

    with open(candidate, "w", encoding="utf-8") as f:
        f.write(text)

gw_props = "android/gradle/wrapper/gradle-wrapper.properties"
if os.path.exists(gw_props):
    with open(gw_props, "r", encoding="utf-8") as f:
        gw_text = f.read()
    gw_text = re.sub(r"gradle-[\d.]+-(bin|all)\.zip", r"gradle-8.7-\1.zip", gw_text)
    with open(gw_props, "w", encoding="utf-8") as f:
        f.write(gw_text)

for app_file in ["android/app/build.gradle", "android/app/build.gradle.kts"]:
    if os.path.exists(app_file):
        with open(app_file, "r", encoding="utf-8") as f:
            content = f.read()
        content = re.sub(r"minSdk\s*=\s*\d+", "minSdk = 29", content)
        content = re.sub(r"minSdkVersion\s+\d+", "minSdkVersion 29", content)
        content = re.sub(r"targetSdk\s*=\s*\d+", "targetSdk = 34", content)
        content = re.sub(r"targetSdkVersion\s+\d+", "targetSdkVersion 34", content)
        if "org.jetbrains.kotlinx:kotlinx-coroutines-android" not in content:
            content += '\ndependencies {\n    implementation("org.jetbrains.kotlinx:kotlinx-coroutines-android:1.8.1")\n}\n'
        with open(app_file, "w", encoding="utf-8") as f:
            f.write(content)
        break
