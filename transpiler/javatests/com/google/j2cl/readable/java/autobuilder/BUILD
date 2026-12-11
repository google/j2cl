load(
    "//transpiler/javatests/com/google/j2cl/readable:readable_example.bzl",
    "readable_example",
)

package(
    default_applicable_licenses = ["//:j2cl_license"],
    licenses = ["reciprocal"],
)

readable_example(
    srcs = glob(["*.java"]),
    generate_kt_web_readables = True,
    deps = [
        "//third_party:auto_value-j2cl",
        "//third_party:jsinterop-annotations-j2cl",
        "//third_party:jsr305_annotations-j2cl",
    ],
)
