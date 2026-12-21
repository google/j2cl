"""j2cl_library_with_j2wasm_emulation build macro"""

load(":j2cl_common.bzl", "j2cl_common")
load(":j2cl_library.bzl", "generate_parallel_j2wasm_library", "j2cl_library")
load(":j2cl_util.bzl", "to_parallel_target")
load(":j2wasm_common.bzl", "j2wasm_common")

visibility(["//build_defs/..."])

def j2cl_library_with_j2wasm_emulation(
        name,
        srcs = [],
        deps = [],
        exports = [],
        srcs_j2wasm = None,
        deps_j2wasm = None,
        exports_j2wasm = None,
        **kwargs):
    """Defines a J2CL / J2Wasm library pair.

    Similar to j2cl_library, except that it explicitly supports experimental_emulate_j2wasm by
    taking srcs/deps/exports for J2Wasm, which are also used by the j2cl_library when emulating
    J2Wasm.

    Logically equivalent to this:

    # The j2cl_library which supports experimental_emulate_j2wasm.
    j2cl_library(
        name = name,
        srcs = select({
            "//...:experimental_emulate_j2wasm_enabled": srcs_j2wasm or srcs,
            "//conditions:default": srcs,
        }),
        deps = select({
            "//...:experimental_emulate_j2wasm_enabled": to_j2cl_name(deps_j2wasm) or deps,
            "//conditions:default": deps,
        }),
        exports = select({
            "//...:experimental_emulate_j2wasm_enabled": to_j2cl_name(exports_j2wasm) or exports,
            "//conditions:default": exports,
        }),
        **kwargs
    )

    # The parallel j2wasm_library which is used for normal J2Wasm build NOT for emulation.
    j2wasm_library(
        name = name + "-j2wasm",
        srcs = srcs_j2wasm or srcs,
        deps = deps_j2wasm or deps,
        exports = exports_j2wasm or exports,
        **kwargs
    )

    Intended to support the following:

    1. A j2cl_library that lives alongside an existing j2wasm_library, to provide the same sources
       as j2wasm_library for experimental_emulate_j2wasm.
    2. A j2cl_library/j2wasm_library that is only compatible with J2Wasm, i.e. the -j2cl target is
       always referenced under experimental_emulate_j2wasm.

    Args:
      name: Name of the j2cl_library.
      srcs: J2CL srcs.
      deps: J2CL deps.
      exports: J2CL exports.
      srcs_j2wasm: Srcs for the J2Wasm library, also used by the j2cl_library when
        experimental_emulate_j2wasm is enabled. Defaults to `srcs`.
      deps_j2wasm: Deps for the J2Wasm library. Defaults to `deps`, with `-j2cl` and `j2cl_proto`
        targets mapped to J2Wasm counterparts. Unsuffixed targets (e.g. js_library) are passed
        as is, which is a noted difference from `j2cl_library`. So `deps` with an unsuffixed
        `j2cl_library` requires setting `deps_j2wasm`. When set, used as is, and also used by the
        j2cl_library when experimental_emulate_j2wasm is enabled, with `-j2wasm` and
        `j2wasm_proto` targets mapped back to J2CL counterparts.
      exports_j2wasm: J2Wasm exports. Defaults to `exports`, mapped like `deps_j2wasm`.
    """

    if j2cl_common.has_kotlin_srcs(srcs, kwargs.get("kt_common_srcs")):
        fail("Kotlin sources are not supported by j2cl_library_with_j2wasm_emulation")

    j2cl_args = dict(kwargs)

    j2cl_library(
        name = name,
        srcs = _select_for_j2wasm_emulation(srcs, srcs_j2wasm),
        deps = _select_for_j2wasm_emulation(deps, _to_j2cl_targets(deps_j2wasm)),
        exports = _select_for_j2wasm_emulation(exports, _to_j2cl_targets(exports_j2wasm)),
        generate_j2wasm_library = False,
        generate_j2kt_native_library = False,
        generate_j2kt_jvm_library = False,
        **j2cl_args
    )

    generate_parallel_j2wasm_library(
        name = name,
        args = dict(
            kwargs,
            srcs = _select_j2wasm_variant(srcs, srcs_j2wasm),
            deps = _to_j2wasm_targets(deps, deps_j2wasm),
            exports = _to_j2wasm_targets(exports, exports_j2wasm),
        ),
        # Deps and exports are already mapped above.
        to_j2wasm_target_name = lambda target_name: target_name,
        generate_build_test = kwargs.get("generate_build_test"),
        tags = kwargs.get("tags", []),
    )

def _select_for_j2wasm_emulation(j2cl_value, emulated_value):
    if emulated_value == None or emulated_value == j2cl_value:
        return j2cl_value
    return select({
        Label("//build_defs/internal_do_not_use:experimental_emulate_j2wasm_enabled"): emulated_value,
        "//conditions:default": j2cl_value,
    })

def _select_j2wasm_variant(j2cl_value, j2wasm_value):
    return j2cl_value if j2wasm_value == None else j2wasm_value

def _to_j2wasm_targets(j2cl_targets, j2wasm_targets):
    """Returns explicit J2Wasm targets as is, otherwise maps the J2CL targets."""
    if j2wasm_targets != None:
        return j2wasm_targets

    # TODO(b/594824747): See if we can apply to_j2wasm_name_if_j2cl more broadly or make it
    # the default.
    # Use to_j2wasm_name_if_j2cl instead of to_j2wasm_name because we encounter some JS deps
    # without a suffix. to_j2wasm_name would incorrectly add -j2wasm.
    return [to_parallel_target(t, j2wasm_common.to_j2wasm_name_if_j2cl) for t in j2cl_targets]

def _to_j2cl_targets(j2wasm_targets):
    """Maps explicit J2Wasm targets back to J2CL targets for emulation, or None if not set."""
    if j2wasm_targets == None:
        return None
    return [to_parallel_target(t, j2wasm_common.to_j2cl_name_if_j2wasm) for t in j2wasm_targets]
