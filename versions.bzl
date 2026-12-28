# Copyright (C) 2020 Square, Inc.
#
# Licensed under the Apache License, Version 2.0 (the "License"); you may not use this file except
# in compliance with the License. You may obtain a copy of the License at
#
# http://www.apache.org/licenses/LICENSE-2.0
#
# Unless required by applicable law or agreed to in writing, software distributed under the License
# is distributed on an "AS IS" BASIS, WITHOUT WARRANTIES OR CONDITIONS OF ANY KIND, either express
# or implied. See the License for the specific language governing permissions and limitations under
# the License.

# Main library metadata:
# library version - change in release branches. This should always be "HEAD-SNAPSHOT" at main HEAD
load("//tools/release:release_metadata.bzl", "developer", "metadata")

LIBRARY_VERSION = "HEAD-SNAPSHOT"  # Don't refactor this without altering scripts/deploy.main.kts
LIBRARY_METADATA = metadata(
    name = "Maven Archeologist",
    description = "A thin API for resolving and downloading Maven artifacts and metadata",
    group_id = "com.geekinasuit",
    artifact_id = "maven-archeologist",
    # library version - change in release branches.
    # This should always be "HEAD-SNAPSHOT" at main HEAD
    version = LIBRARY_VERSION,
    target = "//src/main/java/com/squareup/tools/maven/resolution",
    license = "Apache-2.0",  # SPDX token for Apache 2.0
    github_slug = "geekinasuit/maven-archeologist",
    developers = [developer("cgruber", "Christian Gruber", "christian@geekinasuit.com")],
)

# What language compliance levels are we configuring
JAVA_LANGUAGE_LEVEL = "1.8"

# The lowest level kotlinc 2.5.0 accepts (it warns that 2.2 is deprecated). It sets the metadata
# version of the published classes, and so which Kotlin compilers can consume them.
KOTLIN_LANGUAGE_LEVEL = "2.2"

# What version of kotlin are we using. rules_kotlin (pinned in MODULE.bazel) supplies its default
# kotlinc (2.5.0 for v2.5.0); this constant drives the kotlin-stdlib/kotlin-reflect maven
# coordinates below, which must match the compiler.
KOTLIN_VERSION = "2.5.0"

MAVEN_LIBRARY_VERSION = "3.9.16"

DIRECT_ARTIFACTS = {
    "com.github.ajalt:clikt:2.6.0": {
        "insecure": True,
        "exclude": ["org.jetbrains.kotlin:kotlin-stdlib-common"],  # no jar since Kotlin 2.x
    },
    "com.google.truth:truth:1.0": {
        "insecure": True,
        "testonly": True,
        "exclude": ["com.google.auto.value:auto-value-annotations"],
    },
    "com.google.guava:guava:27.1-jre": {
        "insecure": True,
        "testonly": True,
        "exclude": ["com.google.guava:failureaccess", "com.google.guava:listenablefuture"],
    },
    # okio 3.x's root `okio` artifact is a Kotlin multiplatform stub with no JVM classes, so depend
    # on okio-jvm and keep the stub off the classpath.
    "com.squareup.okhttp3:okhttp:4.12.1": {
        "insecure": True,
        "exclude": ["com.squareup.okio:okio"],
    },
    "com.squareup.okio:okio-jvm:3.9.1": {"insecure": True},
    "com.squareup.moshi:moshi:1.15.2": {"insecure": True},
    "com.squareup.moshi:moshi-kotlin:1.15.2": {"insecure": True},
    "org.apache.maven:maven-artifact:%s" % MAVEN_LIBRARY_VERSION: {"insecure": True},
    "org.apache.maven:maven-builder-support:%s" % MAVEN_LIBRARY_VERSION: {"insecure": True},
    "org.apache.maven:maven-model:%s" % MAVEN_LIBRARY_VERSION: {"insecure": True},
    "org.apache.maven:maven-model-builder:%s" % MAVEN_LIBRARY_VERSION: {
        "insecure": True,
        "exclude": [
            "javax.inject:javax.inject",
            "org.eclipse.sisu:org.eclipse.sisu.inject",
            "org.ow2.asm:asm",  # declared, but no maven-model-builder class references it
        ],
    },
    "junit:junit:4.13": {"insecure": True, "testonly": True},
}

TRANSITIVE_ARTIFACTS = [
    "com.google.code.findbugs:jsr305:3.0.2",
    "com.google.errorprone:error_prone_annotations:2.3.1",
    "com.google.guava:failureaccess:1.0.1",
    "com.google.guava:listenablefuture:9999.0-empty-to-avoid-conflict-with-guava",
    "com.google.j2objc:j2objc-annotations:1.1",
    "com.googlecode.java-diff-utils:diffutils:1.3.0",
    "org.checkerframework:checker-compat-qual:2.5.5",
    "org.checkerframework:checker-qual:2.5.2",
    "org.codehaus.mojo:animal-sniffer-annotations:1.17",
    "org.codehaus.plexus:plexus-interpolation:1.29",
    "org.codehaus.plexus:plexus-utils:3.6.1",
    "org.hamcrest:hamcrest-core:1.3",
    "org.jetbrains.kotlin:kotlin-stdlib-jdk7:%s" % KOTLIN_VERSION,
    "org.jetbrains.kotlin:kotlin-stdlib-jdk8:%s" % KOTLIN_VERSION,
    "org.jetbrains.kotlin:kotlin-stdlib:%s" % KOTLIN_VERSION,
    "org.jetbrains.kotlin:kotlin-reflect:%s" % KOTLIN_VERSION,
    "org.jetbrains:annotations:13.0",
]

def maven_artifacts():
    artifacts = {}
    artifacts.update(DIRECT_ARTIFACTS)
    for artifact in TRANSITIVE_ARTIFACTS:
        artifacts.update({artifact: {"insecure": True}})
    return artifacts
