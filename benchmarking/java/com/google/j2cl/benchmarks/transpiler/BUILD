load("//benchmarking/java/com/google/j2cl/benchmarking:benchmarks.bzl", "benchmark", "gen_benchmark_suite")
load("@rules_java//java:defs.bzl", "java_library")

package(
    default_applicable_licenses = ["//:j2cl_license"],
    licenses = ["reciprocal"],
)

java_library(
    name = "transpiler_benchmark_base",
    testonly = 1,
    srcs = ["AbstractTranspilerBenchmark.java"],
    deps = [
        "//benchmarking/java/com/google/j2cl/benchmarking/framework",
        "//transpiler/javatests/com/google/j2cl/transpiler:tester_lib_public",
    ],
)

benchmark(
    name = "JavacCompileBenchmark",
    data = [
        "//samples/box2d/src/main/java:libbox2d_library-j2cl-src.jar",
    ],
    jvm_only = True,
    # Too slow to run as part of presubmits.
    perfgate_test_tags = [
        "manual",
        "notap",
        "guitar",
    ],
    deps = [
        ":transpiler_benchmark_base",
        "//transpiler/javatests/com/google/j2cl/transpiler:tester_lib_public",
    ],
)

benchmark(
    name = "JavacWasmCompileBenchmark",
    data = [
        "//samples/box2d/src/main/java:libbox2d_library-j2cl-src.jar",
    ],
    jvm_only = True,
    # Too slow to run as part of presubmits.
    perfgate_test_tags = [
        "manual",
        "notap",
        "guitar",
    ],
    deps = [
        ":transpiler_benchmark_base",
        "//transpiler/javatests/com/google/j2cl/transpiler:tester_lib_public",
    ],
)

gen_benchmark_suite(name = "transpiler")
