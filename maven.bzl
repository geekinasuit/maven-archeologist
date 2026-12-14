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
"""Module extension that creates the @maven repository from versions.bzl's artifact list."""

load("@maven_repository_rules//maven:maven.bzl", "maven_repository_specification")
load("//:versions.bzl", "maven_artifacts")

def _maven_deps_impl(module_ctx):
    maven_repository_specification(
        name = "maven",
        artifacts = maven_artifacts(),
        repository_urls = {"central": "https://repo1.maven.org/maven2"},
    )

    # The extension's output is a pure function of versions.bzl, so keep it out of
    # MODULE.bazel.lock; otherwise every versions.bzl edit (e.g. a release version bump) leaves the
    # lockfile stale.
    return module_ctx.extension_metadata(reproducible = True)

maven_deps = module_extension(implementation = _maven_deps_impl)
