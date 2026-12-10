# Description:
#   Build rules used by J2CL and BUILD targets used by the rules.

load("@bazel_skylib//rules:common_settings.bzl", "bool_flag", "string_flag")
load(":j2cl_library.bzl", "j2cl_library")
load(":j2kt_library.bzl", "j2kt_jvm_library", "j2kt_native_library")
load(":j2wasm_common.bzl", "J2WASM_FEATURE_SET", "J2WASM_FEATURE_SET_VALUES")
load(":j2wasm_library.bzl", "j2wasm_library")

package(
    default_applicable_licenses = ["//:j2cl_license"],
    default_visibility = ["//visibility:public"],
    licenses = ["reciprocal"],
)

##########################################################
#                                                        #
#  __          __     _____  _   _ _____ _   _  _____    #
#  \ \        / /\   |  __ \| \ | |_   _| \ | |/ ____|   #
#   \ \  /\  / /  \  | |__) |  \| | | | |  \| | |  __    #
#    \ \/  \/ / /\ \ |  _  /| . ` | | | | . ` | | |_ |   #
#     \  /\  / ____ \| | \ \| |\  |_| |_| |\  | |__| |   #
#      \/  \/_/    \_\_|  \_\_| \_|_____|_| \_|\_____|   #
#                                                        #
#                                                        #
##########################################################
# Never depend on any of the targets in this BUILD file  #
# manually. They are used within tools/build rules and   #
# and should actually be private, but Blaze does not     #
# support this yet, b/34359566.                          #
##########################################################

# ***************************************************
# Transpiler related
# ***************************************************

config_setting(
    name = "j2kt_web_production_environment",
    flag_values = {
        "//:j2kt_web_environment": "production",
    },
)

config_setting(
    name = "j2kt_web_experimental_environment",
    flag_values = {
        "//:j2kt_web_environment": "experimental",
    },
)

config_setting(
    name = "j2kt_web_staging_environment",
    flag_values = {
        "//:j2kt_web_environment": "staging",
    },
)

config_setting(
    name = "j2kt_web_disabled",
    flag_values = {
        "//:j2kt_web_environment": "disabled",
    },
)

# Causes j2cl_library to behave like j2wasm_library (using the
# custom_descriptors_jsinterop feature set).
bool_flag(
    name = "experimental_emulate_j2wasm",
    build_setting_default = False,
)

config_setting(
    name = "experimental_emulate_j2wasm_enabled",
    flag_values = {
        ":experimental_emulate_j2wasm": "true",
    },
)

string_flag(
    name = "j2wasm_feature_set",
    build_setting_default = J2WASM_FEATURE_SET.UNSPECIFIED,
    values = J2WASM_FEATURE_SET_VALUES,
)

# ***************************************************
# Standard library related
# ***************************************************

# ***************************************************
# JUnit related
# ***************************************************

j2cl_library(
    name = "internal_junit_annotations",
    testonly = 1,
    exports = [
        "//junit/generator/java/com/google/j2cl/junit/apt:internal_junit_annotations",
    ],
)

j2kt_native_library(
    name = "internal_junit_runtime-j2kt-native",
    testonly = 1,
    exports = [
        "//junit/generator/java/com/google/j2cl/junit/runtime:testcase_violator-j2kt-native",
        "//third_party:junit-j2kt-native",
    ],
)

j2kt_jvm_library(
    name = "internal_junit_runtime-j2kt-jvm",
    testonly = 1,
    exports = [
        "//junit/generator/java/com/google/j2cl/junit/runtime:testcase_violator-j2kt-jvm",
        "//third_party:junit-j2kt-jvm",
    ],
)

j2wasm_library(
    name = "internal_junit_runtime-j2wasm",
    testonly = 1,
    exports = [
        "//junit/generator/java/com/google/j2cl/junit/runtime:internal_assumption_violated_exception-j2wasm",
        "//junit/generator/java/com/google/j2cl/junit/runtime:jsunit_helpers-j2wasm",
        "//junit/generator/java/com/google/j2cl/junit/runtime:testcase_violator-j2wasm",
    ],
)

j2cl_library(
    name = "internal_junit_runtime",
    testonly = 1,
    exports = [
        "//:jsinterop-annotations-j2cl",
        "//junit/generator/java/com/google/j2cl/junit/runtime:internal_assumption_violated_exception-j2cl",
        "//junit/generator/java/com/google/j2cl/junit/runtime:jsunit_helpers-j2cl",
        "//junit/generator/java/com/google/j2cl/junit/runtime:testcase_violator-j2cl",
    ],
)

alias(
    name = "internal_j2cl_test_suite",
    actual = "//junit/generator/java/com/google/j2cl/junit/runtime:internal_j2cl_test_suite",
)

alias(
    name = "closure_testcase",
    actual = "//third_party:closure_testcase",
)

TEST_BZL_SRCS = glob(
    [
        "*_test*.bzl",
        "*_suite*.bzl",
    ],
    exclude = ["j2cl_library_build_test.bzl"],
)
