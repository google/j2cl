load("//build_defs:rules.bzl", "j2cl_library")
load(
    "//transpiler/javatests/com/google/j2cl/readable:readable_example.bzl",
    "readable_example",
)

package(
    default_applicable_licenses = ["//:j2cl_license"],
    licenses = ["reciprocal"],
)

j2cl_library(
    name = "java",
    srcs = glob(
        ["*.java"],
        exclude = [
            "JavaBoxFactory.java",
            "JavaIntSetExtendingIntermediateKotlinIntSet.java",
        ],
    ),
    deps = ["//third_party:jsinterop-annotations-j2cl"],
)

j2cl_library(
    name = "intermediate_kotlin",
    srcs = [
        "IntermediateKotlinBox.kt",
        "IntermediateKotlinIntSet.kt",
    ],
    deps = [":java"],
)

j2cl_library(
    name = "intermediate_java",
    srcs = [
        "JavaBoxFactory.java",
        "JavaIntSetExtendingIntermediateKotlinIntSet.java",
    ],
    deps = [":intermediate_kotlin"],
)

readable_example(
    srcs = glob(
        ["*.kt"],
        exclude = [
            "IntermediateKotlinBox.kt",
            "IntermediateKotlinIntSet.kt",
        ],
    ),
    deps = [
        ":intermediate_java",
        ":intermediate_kotlin",
        ":java",
    ],
)
