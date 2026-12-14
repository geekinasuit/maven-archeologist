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
workspace(name = "maven_archeologist")

load("@bazel_tools//tools/build_defs/repo:http.bzl", "http_archive")
load(
    "//:versions.bzl",
    "KOTLIN_RULES_SHA",
    "KOTLIN_RULES_URL",
    "MAVEN_REPOSITORY_RULES_FORK",
    "MAVEN_REPOSITORY_RULES_INTEGRITY",
    "MAVEN_REPOSITORY_RULES_VERSION",
    "RULES_JAVA_INTEGRITY",
    "RULES_JAVA_URL",
    "RULES_PYTHON_INTEGRITY",
    "RULES_PYTHON_URL",
    "RULES_PYTHON_VERSION",
    "maven_artifacts",
)

# rules_python and rules_java are declared AHEAD of rules_kotlin: kotlin_repositories() uses
# maybe() (first-wins) and would otherwise pull versions too old for Bazel 8.
http_archive(
    name = "rules_python",
    integrity = RULES_PYTHON_INTEGRITY,
    strip_prefix = "rules_python-%s" % RULES_PYTHON_VERSION,
    urls = [RULES_PYTHON_URL],
)

http_archive(
    name = "rules_java",
    integrity = RULES_JAVA_INTEGRITY,
    urls = [RULES_JAVA_URL],
)

load("@rules_java//java:rules_java_deps.bzl", "rules_java_dependencies")

rules_java_dependencies()

load("@bazel_features//:deps.bzl", "bazel_features_deps")

bazel_features_deps()

load("@com_google_protobuf//bazel/private:proto_bazel_features.bzl", "proto_bazel_features")

proto_bazel_features(name = "proto_bazel_features")

load("@rules_java//java:repositories.bzl", "rules_java_toolchains")

rules_java_toolchains()

# Load the kotlin rules repository, and setup kotlin rules and toolchain.
http_archive(
    name = "rules_kotlin",
    sha256 = KOTLIN_RULES_SHA,
    urls = [KOTLIN_RULES_URL],
)

load("@rules_kotlin//kotlin:repositories.bzl", "kotlin_repositories")

# No args: use the rules' default kotlinc (1.9.23 for v1.9.6).
kotlin_repositories()

register_toolchains("//:kotlin_toolchain")

http_archive(
    name = "maven_repository_rules",
    integrity = MAVEN_REPOSITORY_RULES_INTEGRITY,
    strip_prefix = "bazel_maven_repository-%s" % MAVEN_REPOSITORY_RULES_VERSION,
    urls = ["https://github.com/%s/bazel_maven_repository/archive/%s.zip" % (MAVEN_REPOSITORY_RULES_FORK, MAVEN_REPOSITORY_RULES_VERSION)],
)

load("@maven_repository_rules//maven:maven.bzl", "maven_repository_specification")

maven_repository_specification(
    name = "maven",
    artifacts = maven_artifacts(),
    repository_urls = {"central": "https://repo1.maven.org/maven2"},
)
