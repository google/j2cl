load("//build_defs:rules.bzl", "j2wasm_library")
load(
    "//transpiler/javatests/com/google/j2cl/readable:readable_example.bzl",
    "readable_example",
)

package(
    default_applicable_licenses = ["//:j2cl_license"],
    licenses = ["reciprocal"],
)

j2wasm_library(
    name = "readable-j2wasm",
    srcs = glob(
        [
            "*.java",
            "super-wasm/*.java",
            "native_sources/*.js",
        ],
        exclude = ["NativeJsTypeInterfaceWithOverlayImpl.java"],
    ),
    deps = [
        "//third_party:jsinterop-annotations-j2wasm",
    ],
)

readable_example(
    srcs = glob([
        "*.java",
        "native_sources/*.js",
    ]),
    # Native JsType does not make sense for j2kt-native.
    build_kt_native_readables = False,
    deps = [
        "//third_party:jsinterop-annotations-j2cl",
    ],
)
