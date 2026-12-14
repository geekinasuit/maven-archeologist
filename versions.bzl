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
KOTLIN_LANGUAGE_LEVEL = "1.5"

# What version of kotlin are we using. kotlin_repositories() uses the rules' default kotlinc
# (1.9.23 for rules_kotlin v1.9.6), so no explicit compiler pin is needed; this constant drives
# the kotlin-stdlib/kotlin-reflect maven coordinates below, which must match the compiler.
KOTLIN_VERSION = "1.9.23"

# What version of the kotlin rules are we using. v1.9.6 is the last 1.x release (see ARCH-002 for
# why not 2.x); it matches the bazel_maven_repository fork.
KOTLIN_RULES_VERSION = "v1.9.6"
KOTLIN_RULES_FORK = "bazelbuild"
KOTLIN_RULES_SHA = "3b772976fec7bdcda1d84b9d39b176589424c047eb2175bed09aac630e50af43"
KOTLIN_RULES_URL = "https://github.com/{fork}/rules_kotlin/releases/download/{version}/rules_kotlin-{version}.tar.gz".format(
    fork = KOTLIN_RULES_FORK,
    version = KOTLIN_RULES_VERSION,
)

# rules_java is declared ahead of rules_kotlin so it wins over the older one kotlin_repositories()
# would pull (maybe() is first-wins). Bazel 8 needs rules_java 8.x: java rules moved out of Bazel.
RULES_JAVA_VERSION = "8.14.0"
RULES_JAVA_INTEGRITY = "sha256-u+fZQ2DMntRgfsX9lJlf0exB6EJXAgtvCeZAVSgeyxI="
RULES_JAVA_URL = "https://github.com/bazelbuild/rules_java/releases/download/{version}/rules_java-{version}.tar.gz".format(
    version = RULES_JAVA_VERSION,
)

# Declared ahead of rules_kotlin so it wins over the older rules_python kotlin_repositories() would
# pull (maybe() is first-wins).
RULES_PYTHON_VERSION = "0.40.0"
RULES_PYTHON_INTEGRITY = "sha256-aQ4BQXJKu1aCZ+ADx7bZpUkl30DCdahwpNk0Fh3J3VM="
RULES_PYTHON_URL = "https://github.com/bazelbuild/rules_python/releases/download/{version}/rules_python-{version}.tar.gz".format(
    version = RULES_PYTHON_VERSION,
)

# The geekinasuit fork of bazel_maven_repository (square's 2.0.0-alpha-5 fails on Bazel 7+). No
# tagged release exists yet, so pinned by commit SHA on the fork's master branch.
MAVEN_REPOSITORY_RULES_FORK = "geekinasuit"
MAVEN_REPOSITORY_RULES_VERSION = "800ab0047b73e898f3b2f9e7bd683cb97f4b3aa0"
MAVEN_REPOSITORY_RULES_INTEGRITY = "sha256-/4H2Qg4kx3yjtaTh4/PWsgn3GqcB2P2kzeddp9rwZ1s="

MAVEN_LIBRARY_VERSION = "3.9.16"

DIRECT_ARTIFACTS = {
    "com.github.ajalt:clikt:2.6.0": {"insecure": True},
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
    # okhttp 5.x and okio-jvm >= 3.10 are built with Kotlin 2.1 (they declare kotlin-stdlib
    # 2.1.x); they wait for this repo's Kotlin toolchain to move to 2.x. okio 3.x's root `okio`
    # artifact is a Kotlin multiplatform stub with no JVM classes, so depend on okio-jvm and keep
    # the stub off the classpath.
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
    "org.jetbrains.kotlin:kotlin-stdlib-common:%s" % KOTLIN_VERSION,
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
