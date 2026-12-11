load("@rules_java//java:defs.bzl", "java_test")

package(
    default_applicable_licenses = ["//:j2cl_license"],
    licenses = ["reciprocal"],
)

java_test(
    name = "NestedTypeTraversalTest",
    srcs = ["NestedTypeTraversalTest.java"],
    deps = [
        "//third_party:guava",
        "//third_party:junit",
        "//third_party:truth",
        "//transpiler/java/com/google/j2cl/common",
        "//transpiler/java/com/google/j2cl/common/visitor",
        "//transpiler/java/com/google/j2cl/transpiler/ast",
    ],
)
