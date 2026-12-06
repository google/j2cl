/*
 * Copyright 2020 Google Inc.
 *
 * Licensed under the Apache License, Version 2.0 (the "License"); you may not
 * use this file except in compliance with the License. You may obtain a copy of
 * the License at
 *
 * http://www.apache.org/licenses/LICENSE-2.0
 *
 * Unless required by applicable law or agreed to in writing, software
 * distributed under the License is distributed on an "AS IS" BASIS, WITHOUT
 * WARRANTIES OR CONDITIONS OF ANY KIND, either express or implied. See the
 * License for the specific language governing permissions and limitations under
 * the License.
 */
package com.google.j2cl.transpiler.backend.wasm;

import static com.google.common.base.Preconditions.checkNotNull;
import static com.google.common.base.Predicates.not;
import static com.google.common.collect.ImmutableList.toImmutableList;
import static com.google.j2cl.transpiler.ast.AstUtils.hasOwnWasmJsPrototype;
import static com.google.j2cl.transpiler.backend.wasm.WasmGenerationEnvironment.getWasmInfo;
import static com.google.j2cl.transpiler.backend.wasm.WasmGenerationEnvironment.hasWasmTypeLayout;
import static java.lang.String.format;

import com.google.common.collect.ImmutableList;
import com.google.j2cl.common.StringUtils;
import com.google.j2cl.transpiler.ast.AbstractVisitor;
import com.google.j2cl.transpiler.ast.ArrayLiteral;
import com.google.j2cl.transpiler.ast.ArrayTypeDescriptor;
import com.google.j2cl.transpiler.ast.AstUtils;
import com.google.j2cl.transpiler.ast.Block;
import com.google.j2cl.transpiler.ast.DeclaredTypeDescriptor;
import com.google.j2cl.transpiler.ast.Expression;
import com.google.j2cl.transpiler.ast.FieldDescriptor;
import com.google.j2cl.transpiler.ast.IfStatement;
import com.google.j2cl.transpiler.ast.Library;
import com.google.j2cl.transpiler.ast.Method;
import com.google.j2cl.transpiler.ast.MethodDescriptor;
import com.google.j2cl.transpiler.ast.MethodDescriptor.ParameterDescriptor;
import com.google.j2cl.transpiler.ast.NumberLiteral;
import com.google.j2cl.transpiler.ast.PrimitiveTypeDescriptor;
import com.google.j2cl.transpiler.ast.ReturnStatement;
import com.google.j2cl.transpiler.ast.Statement;
import com.google.j2cl.transpiler.ast.ThrowStatement;
import com.google.j2cl.transpiler.ast.Type;
import com.google.j2cl.transpiler.ast.TypeDeclaration;
import com.google.j2cl.transpiler.ast.TypeDescriptor;
import com.google.j2cl.transpiler.ast.TypeDescriptors;
import com.google.j2cl.transpiler.ast.Variable;
import com.google.j2cl.transpiler.backend.common.SourceBuilder;
import java.util.ArrayList;
import java.util.Collection;
import java.util.Comparator;
import java.util.HashSet;
import java.util.List;
import java.util.Set;
import java.util.function.Consumer;
import java.util.function.Function;
import javax.annotation.Nullable;

/** Generates all the syntactic .wat constructs for wasm. */
public class WasmConstructsGenerator {

  private final SourceBuilder builder;
  private final WasmGenerationEnvironment environment;
  private final String sourceMappingPathPrefix;

  public WasmConstructsGenerator(
      WasmGenerationEnvironment environment,
      SourceBuilder builder,
      String sourceMappingPathPrefix) {
    this.environment = environment;
    this.builder = builder;
    this.sourceMappingPathPrefix = sourceMappingPathPrefix;
  }

  void emitDataSegments(Library library) {
    library.accept(
        new AbstractVisitor() {
          @Override
          public void exitArrayLiteral(ArrayLiteral arrayLiteral) {
            if (canBeMovedToDataSegment(arrayLiteral)
                && environment.registerDataSegmentLiteral(
                    arrayLiteral, getCurrentType().getDeclaration().getQualifiedBinaryName())) {
              var dataElementName = environment.getDataElementNameForLiteral(arrayLiteral);
              builder.newLine();
              builder.append(
                  format("(data %s \"%s\")", dataElementName, toDataString(arrayLiteral)));
            }
          }
        });
  }

  private boolean canBeMovedToDataSegment(ArrayLiteral arrayLiteral) {
    return TypeDescriptors.isNonVoidPrimitiveType(
            arrayLiteral.getTypeDescriptor().getComponentTypeDescriptor())
        && arrayLiteral.getValueExpressions().stream().allMatch(NumberLiteral.class::isInstance);
  }

  /**
   * Encodes an array literal of primitive values as a sequence of bytes, in UTF8 encoding for
   * readability.
   */
  private String toDataString(ArrayLiteral arrayLiteral) {
    PrimitiveTypeDescriptor componentTypeDescriptor =
        (PrimitiveTypeDescriptor) arrayLiteral.getTypeDescriptor().getComponentTypeDescriptor();
    int sizeInBits = componentTypeDescriptor.getWidth();
    List<Expression> valueExpressions = arrayLiteral.getValueExpressions();

    // Preallocate the stringbuilder to hold the encoded data since its size its already known.
    StringBuilder sb = new StringBuilder(valueExpressions.size() * (sizeInBits / 8));
    for (Expression expression : valueExpressions) {
      NumberLiteral literal = (NumberLiteral) expression;
      long value;
      PrimitiveTypeDescriptor typeDescriptor = literal.getTypeDescriptor();
      if (TypeDescriptors.isPrimitiveFloat(typeDescriptor)) {
        value = Float.floatToRawIntBits(literal.getValue().floatValue());
      } else if (TypeDescriptors.isPrimitiveDouble(typeDescriptor)) {
        value = Double.doubleToRawLongBits(literal.getValue().doubleValue());
      } else {
        value = literal.getValue().longValue();
      }

      for (int s = sizeInBits; s > 0; s -= 8, value >>>= 8) {
        sb.append(StringUtils.escapeAsUtf8((int) (value & 0xFF)));
      }
    }
    return sb.toString();
  }

  public void emitGlobals(Library library) {
    emitStaticFieldGlobals(library);
  }

  void emitFunctionType(String typeName, MethodDescriptor m) {
    builder.newLine();
    builder.append(format("(type %s (func", typeName));
    emitFunctionParameterTypes(m);
    emitFunctionResultType(m);
    builder.append("))");
  }

  void emitBinaryenIntrinsicImport(String typeName, MethodDescriptor m) {
    builder.newLine();
    builder.append(
        format(
            "(import \"binaryen-intrinsics\" \"call.without.effects\" " + "(func %s ", typeName));
    emitFunctionParameterTypes(m);
    builder.append(" (param funcref)");
    emitFunctionResultType(m);
    builder.append("))");
  }

  private void emitFunctionParameterTypes(MethodDescriptor methodDescriptor) {
    if (!methodDescriptor.isStatic()) {
      // Add the implicit parameter
      builder.append(
          format(
              " (param (ref %s))",
              environment.getWasmTypeName(TypeDescriptors.get().javaLangObject)));
    }
    methodDescriptor.getAbiDescriptor().getParameterDescriptors().stream()
        .map(ParameterDescriptor::getTypeDescriptor)
        .forEach(t -> builder.append(format(" (param %s)", environment.getWasmType(t))));
  }

  private void emitFunctionResultType(MethodDescriptor methodDescriptor) {
    TypeDescriptor returnTypeDescriptor =
        methodDescriptor.getAbiDescriptor().getReturnTypeDescriptor();
    if (!TypeDescriptors.isPrimitiveVoid(returnTypeDescriptor)) {
      builder.append(format(" (result %s)", environment.getWasmType(returnTypeDescriptor)));
    }
  }

  public void emitExceptionTag() {
    // Declare a tag that will be used for Java exceptions. The tag has a single parameter that is
    // the Throwable object being thrown by the throw instruction.
    // The throw instruction will refer to this tag and will expect a single element in the stack
    // with the type $java.lang.Throwable.
    // TODO(b/277970998): Decide how to handle this hard coded import w.r.t. import generation.
    builder.newLine();
    builder.append("(import \"WebAssembly\" \"JSTag\" (tag $exception.event (param externref)))");
  }

  void renderTypeStructs(Type type) {
    if (!hasWasmTypeLayout(type)) {
      return;
    }

    if (!type.isInterface()) {
      renderTypeStruct(type);
    }

    // Custom descriptors refer to the type struct, so must be rendered afterwards. The forward
    // reference from the type struct to the descriptor is allowed.
    renderTypeVtableStruct(type);
  }

  /**
   * Renders the struct for the vtable of a class or interface.
   *
   * <p>Vtables for interfaces include all methods from their superinterfaces. Calls to interface
   * methods will point to the subinterface, if possible.
   */
  private void renderTypeVtableStruct(Type type) {
    WasmTypeLayout wasmTypeLayout = environment.getWasmTypeLayout(type.getDeclaration());
    renderVtableStruct(type, wasmTypeLayout.getAllPolymorphicMethods());
  }

  private void renderVtableStruct(Type type, Collection<MethodDescriptor> methods) {
    emitWasmStruct(
        type,
        environment::getWasmVtableTypeName,
        // Interface vtables are not custom descriptors.
        /* descriptorClause= */ type.isInterface()
            ? null
            : format("describes %s", environment.getWasmTypeName(type.getTypeDescriptor())),
        () -> renderVtableEntries(type, methods));
  }

  private void renderVtableEntries(Type type, Collection<MethodDescriptor> methodDescriptors) {
    if (environment.isCustomDescriptorsJsInteropEnabled() && !type.isInterface()) {
      // The first entry of the vtable is the JS prototype. This is used to export JsTypes to JS.
      // Because all types extend j.l.Object, they must have this first field to allow vtables to
      // extend each other.
      builder.newLine();
      builder.append("(field $js_prototype (ref null extern))");
    }
    methodDescriptors.forEach(
        m -> {
          builder.newLine();
          builder.append(
              format(
                  "(field $%s (ref %s))", m.getMangledName(), environment.getFunctionTypeName(m)));
        });
  }

  private void emitStaticFieldGlobals(Library library) {
    library.streamTypes().forEach(this::emitStaticFieldGlobals);
  }

  private void emitStaticFieldGlobals(Type type) {
    type.streamStaticFields()
        .forEach(
            field -> {
              builder.newLine();
              builder.append("(global " + environment.getFieldName(field));

              if (field.isCompileTimeConstant()) {
                builder.append(
                    format(
                        " %s", environment.getWasmType(field.getDescriptor().getTypeDescriptor())));
                builder.indent();
                builder.newLine();
                ExpressionTranspiler.render(field.getInitializer(), builder, environment);
                builder.unindent();
              } else {
                builder.append(
                    format(
                        " (mut %s)",
                        environment.getWasmType(field.getDescriptor().getTypeDescriptor())));
                builder.indent();
                builder.newLine();
                ExpressionTranspiler.render(
                    AstUtils.getInitialValue(field.getDescriptor().getTypeDescriptor()),
                    builder,
                    environment);
                builder.unindent();
              }

              builder.newLine();
              builder.append(")");
            });
  }

  void renderJsPrototypeImport(Type type) {
    if (!hasOwnWasmJsPrototype(type.getDeclaration())) {
      return;
    }
    String name = environment.getJsPrototypeGlobalName(type.getDeclaration());
    builder.newLine();
    builder.append(format("(import \"prototypes\" \"%s\" (global %s (ref extern)))", name, name));
  }

  void renderImportedMethods(Type type) {
    type.streamMethods()
        .forEach(
            method -> {
              var jsMethodImport = environment.getJsMethodImport(method.getDescriptor());
              if (jsMethodImport == null) {
                return;
              }
              renderImportedMethod(method, jsMethodImport);
            });
  }

  public void renderImplementedMethods(Type type) {
    type.streamMethods()
        .filter(
            method -> {
              MethodDescriptor methodDescriptor = method.getDescriptor();
              return !methodDescriptor.isAbstract()
                  && !methodDescriptor.isNative()
                  && getWasmInfo(methodDescriptor) == null;
            })
        .forEach(this::renderMethod);
  }

  /**
   * Renders a method that is imported from JS. Imported methods only declare their signature and
   * don't define locals nor a body.
   */
  private void renderImportedMethod(Method method, JsMethodImport jsMethodImport) {
    builder.newLine();
    builder.newLine();
    builder.append(";;; " + method.getReadableDescription());
    builder.newLine();
    builder.append(
        format(
            "(func %s (import \"%s\" \"%s\")",
            environment.getMethodImplementationName(method.getDescriptor()),
            JsImportsGenerator.MODULE,
            jsMethodImport.getImportKey()));
    renderMethodSignature(method);
    // Imports don't define locals nor body.
    builder.unindent();
    builder.newLine();
    builder.append(")");
  }

  /** Renders a method that is defined in Wasm, including its locals and body. */
  private void renderMethod(Method method) {
    MethodDescriptor methodDescriptor = method.getDescriptor();
    builder.newLine();
    builder.newLine();
    builder.append(";;; " + method.getReadableDescription());
    builder.newLine();
    if (methodDescriptor.getOrigin().isWasmJsExport()
        || methodDescriptor.getOrigin().isWasmJsFunctionExport()) {
      builder.appendln("(@binaryen.js.called)");
    }
    builder.append("(func " + environment.getMethodImplementationName(methodDescriptor));
    if (methodDescriptor.getOrigin().isWasmEntryPoint()) {
      builder.append(" (export \"" + methodDescriptor.getName() + "\")");
    }
    renderMethodSignature(method);
    renderMethodBody(method);
    builder.unindent();
    builder.newLine();
    builder.append(")");

    // Declare a function that will be target of dynamic dispatch.
    if (methodDescriptor.isPolymorphic()) {
      builder.newLine();
      builder.append(
          format(
              "(elem declare func %s)",
              environment.getMethodImplementationName(method.getDescriptor())));
    }
  }

  /**
   * Renders the parameters and the return type of a method.
   *
   * <p>Leaves the builder indented so that the caller can emit the method body (or close the
   * declaration for imported methods).
   */
  private void renderMethodSignature(Method method) {
    MethodDescriptor methodDescriptor = method.getDescriptor();
    boolean isNativeConstructor = methodDescriptor.isConstructor() && methodDescriptor.isNative();

    // Emit parameters
    builder.indent();
    // Add the implicit "this" parameter to instance methods and constructors.
    if (isReceiverCastNeeded(methodDescriptor)) {
      builder.newLine();
      builder.append(format("(type %s)", environment.getFunctionTypeName(methodDescriptor)));
      builder.newLine();
      builder.append(
          format(
              "(param $this.untyped (ref %s))",
              environment.getWasmTypeName(TypeDescriptors.get().javaLangObject)));
    } else if (!method.isStatic() && !isNativeConstructor) {
      // Private methods and constructors receive the instance with the actual type.
      // Native constructors do not receive the instance.
      builder.newLine();
      builder.append(
          format(
              "(param $this %s)",
              methodDescriptor.getOrigin().isWasmJsExport()
                  // Export bridges are called from JavaScript with a receiver that is checked at
                  // the boundary, so the receiver can be non-nullable.
                  ? format(
                      "(ref %s)",
                      environment.getWasmTypeName(methodDescriptor.getEnclosingTypeDescriptor()))
                  : getReceiverWasmType(methodDescriptor)));
    }

    for (Variable parameter : method.getParameters()) {
      builder.newLine();
      builder.append(
          "(param "
              + environment.getDeclarationName(parameter)
              + " "
              + environment.getWasmType(parameter.getTypeDescriptor())
              + ")");
    }

    TypeDescriptor returnTypeDescriptor =
        methodDescriptor.getAbiDescriptor().getReturnTypeDescriptor();

    // Emit return type.
    if (!TypeDescriptors.isPrimitiveVoid(returnTypeDescriptor)) {
      builder.newLine();
      builder.append("(result " + environment.getWasmType(returnTypeDescriptor) + ")");
    }
  }

  private String getReceiverWasmType(MethodDescriptor methodDescriptor) {
    DeclaredTypeDescriptor enclosingTypeDescriptor = methodDescriptor.getEnclosingTypeDescriptor();
    if (environment.isCustomDescriptorsJsInteropEnabled()
        && AstUtils.isWasmNativeJsMember(methodDescriptor)) {
      // Handle injected members by making the receiver `anyref`. This avoids making the type (and
      // all types under the same rec group) public, which prevents optimizations and causes errors
      // with exposing types.
      return "anyref";
    }
    return environment.getWasmType(enclosingTypeDescriptor);
  }

  private void renderMethodBody(Method method) {
    MethodDescriptor methodDescriptor = method.getDescriptor();
    DeclaredTypeDescriptor enclosingTypeDescriptor = methodDescriptor.getEnclosingTypeDescriptor();

    // Emit a source mapping at the entry of a method so that when stepping into a method
    // the debugger shows the right source line.
    StatementTranspiler.renderSourceMappingComment(
        sourceMappingPathPrefix, method.getSourcePosition(), builder);

    // Emit locals.
    for (Variable variable : collectLocals(method)) {
      builder.newLine();
      builder.append(
          "(local "
              + environment.getDeclarationName(variable)
              + " "
              + environment.getWasmType(variable.getTypeDescriptor())
              + ")");
    }
    // Introduce the actual $this variable for polymorphic methods and cast the parameter to
    // the right type.
    if (isReceiverCastNeeded(methodDescriptor)) {
      builder.newLine();
      builder.append(format("(local $this %s)", environment.getWasmType(enclosingTypeDescriptor)));
      builder.newLine();
      // Use non-nullable `ref.cast` since the receiver of an instance method should
      // not be null, and it is ok to fail for devirtualized methods if it is.
      builder.append(
          format(
              "(local.set $this (ref.cast (ref %s) (local.get $this.untyped)))",
              environment.getWasmTypeName(enclosingTypeDescriptor)));
    }

    StatementTranspiler.render(method.getBody(), builder, environment);

    TypeDescriptor returnTypeDescriptor =
        methodDescriptor.getAbiDescriptor().getReturnTypeDescriptor();
    if (!TypeDescriptors.isPrimitiveVoid(returnTypeDescriptor)
        && !endsWithReturnOrThrow(method.getBody())) {
      // A method that returns a value will never flow out of the end and will always have an
      // explicit return or throw statements along all paths. If the return statement (or a throw
      // statement) is not seen, add an explicit unreachable instruction to avoid cases that trip
      // the validation of the wasm code.
      builder.newLine();
      builder.append("(unreachable)");
    }
  }

  private static boolean endsWithReturnOrThrow(Statement statement) {
    return switch (statement) {
      case ThrowStatement s -> true;
      case ReturnStatement s -> true;
      case Block b when !b.getStatements().isEmpty() ->
          endsWithReturnOrThrow(b.getStatements().getLast());
      case IfStatement s when s.getElseStatement() != null ->
          endsWithReturnOrThrow(s.getThenStatement())
              && endsWithReturnOrThrow(s.getElseStatement());
      default -> false;
    };
  }

  /**
   * Returns true if the method declares its receiver as `Object` and needs to cast it to the
   * appropriate type.
   *
   * <p>Note that constructors and private methods, that are also passed a receiver, can use the
   * enclosing type directly as they are are not overriding a supertype method and don't need to
   * match the signature.
   */
  private static boolean isReceiverCastNeeded(MethodDescriptor methodDescriptor) {
    return methodDescriptor.isPolymorphic()
        // Native, overlays and default methods (declared in the interface) only end up being called
        // via a static dispatch, hence they can use the more specific receiver type.
        && !methodDescriptor.isNative()
        && !methodDescriptor.isJsOverlay()
        && !methodDescriptor.isDefaultMethod();
  }

  private static List<Variable> collectLocals(Method method) {
    List<Variable> locals = new ArrayList<>();
    method
        .getBody()
        .accept(
            new AbstractVisitor() {
              @Override
              public void exitVariable(Variable variable) {
                locals.add(variable);
              }
            });
    return locals;
  }

  private void renderTypeStruct(Type type) {
    emitWasmStruct(
        type,
        /* structNamer= */ environment::getWasmTypeName,
        /* descriptorClause= */ format(
            "descriptor %s", environment.getWasmVtableTypeName(type.getTypeDescriptor())),
        () -> renderTypeFields(type));
  }

  private void renderTypeFields(Type type) {
    // Optionally emit a vtable field for class dynamic dispatch.
    // If custom descriptors are enabled, the vtable is the descriptor for the struct and not
    // emitted here as a field.
    if (!environment.isCustomDescriptorsEnabled()) {
      builder.newLine();
      builder.append(
          format(
              "(field $vtable (ref %s))",
              environment.getWasmVtableTypeName(type.getTypeDescriptor())));
    }

    // The second field is always the itable for interface method dispatch.
    builder.newLine();
    builder.append(
        format(
            "(field $itable (ref %s))", environment.getWasmItableTypeName(type.getDeclaration())));

    WasmTypeLayout wasmType = environment.getWasmTypeLayout(type.getDeclaration());
    for (FieldDescriptor fieldDescriptor : wasmType.getAllInstanceFields()) {
      builder.newLine();
      String fieldType = environment.getWasmFieldType(fieldDescriptor.getTypeDescriptor());

      // TODO(b/296475021): Cleanup the handling of the arrays elements field.
      if (!environment.isWasmArrayElementsField(fieldDescriptor)) {
        fieldType = format("(mut %s)", fieldType);
      }
      builder.append(format("(field %s %s)", environment.getFieldName(fieldDescriptor), fieldType));
    }
  }

  void emitClassDispatchTables(Library library) {
    // Populate all vtables.
    library
        .streamTypes()
        .filter(WasmGenerationEnvironment::hasWasmTypeLayout)
        .filter(not(Type::isInterface))
        .map(Type::getDeclaration)
        .filter(not(TypeDeclaration::isAbstract))
        .forEach(this::emitVtablesInitialization);
    builder.newLine();
  }

  /** Emits the code to initialize the class vtable structure for {@code typeDeclaration}. */
  private void emitVtablesInitialization(TypeDeclaration typeDeclaration) {
    WasmTypeLayout wasmTypeLayout = environment.getWasmTypeLayout(typeDeclaration);

    builder.newLine();
    // Create the class vtable for this type (which is either a class or an enum) and store it
    // in a global variable to be able to use it to initialize instance of this class.
    builder.append(
        format(
            environment.isCustomDescriptorsEnabled()
                ? "(global %s (ref (exact %s))"
                : "(global %s (ref %s)",
            environment.getWasmVtableGlobalName(typeDeclaration),
            environment.getWasmVtableTypeName(typeDeclaration)));
    builder.indent();
    emitVtableInitialization(typeDeclaration, wasmTypeLayout.getAllPolymorphicMethods());
    builder.unindent();
    builder.newLine();
    builder.append(")");

    Set<TypeDeclaration> emittedInterfaces = new HashSet<>();
    wasmTypeLayout.getAllSuperInterfaces().stream()
        // Ordered by greatest hierarchy depth to ensure that leaf interfaces are emitted first.
        // Subinterface vtables implement the superinterface vtable, making the superinterface
        // vtable redundant and can just reference the previously generated vtable.
        .sorted(Comparator.comparingInt(TypeDeclaration::getTypeHierarchyDepth).reversed())
        .forEach(i -> {
          if (!emittedInterfaces.add(i)) {
            // A vtable instance for this interface was already emitted.
            return;
          }

          builder.newLine();
          builder.append(
              format(
                  "(global %s (ref %s)",
                  environment.getWasmInterfaceVtableGlobalName(i, typeDeclaration),
                  environment.getWasmVtableTypeName(i)));
          builder.indent();
          WasmTypeLayout interfaceTypeLayout = environment.getWasmTypeLayout(i);
          initializeInterfaceVtable(wasmTypeLayout, interfaceTypeLayout);
          builder.unindent();
          builder.newLine();
          builder.append(")");

          // Also emit a reference to this vtable for all superinterfaces that have not already
          // been handled.
          initializeSuperInterfaceVtables(wasmTypeLayout, interfaceTypeLayout, emittedInterfaces);
        });
  }

  private void initializeInterfaceVtable(
      WasmTypeLayout wasmTypeLayout, WasmTypeLayout interfaceTypeLayout) {
    ImmutableList<MethodDescriptor> interfaceMethodImplementations =
        interfaceTypeLayout.getAllPolymorphicMethodsByMangledName().values().stream()
            .map(wasmTypeLayout::getImplementationMethod)
            .collect(toImmutableList());
    emitVtableInitialization(
        interfaceTypeLayout.getTypeDeclaration(), interfaceMethodImplementations);
  }

  private void initializeSuperInterfaceVtables(
      WasmTypeLayout wasmTypeLayout,
      WasmTypeLayout interfaceTypeLayout,
      Set<TypeDeclaration> alreadyEmittedInterfaces) {
    WasmTypeLayout superInterfaceTypeLayout = interfaceTypeLayout.getWasmSupertypeLayout();
    while (superInterfaceTypeLayout != null
        && alreadyEmittedInterfaces.add(superInterfaceTypeLayout.getTypeDeclaration())) {
      builder.newLine();
      builder.append(
          format(
              "(global %s (ref %s) (global.get %s))",
              environment.getWasmInterfaceVtableGlobalName(
                  superInterfaceTypeLayout.getTypeDeclaration(),
                  wasmTypeLayout.getTypeDeclaration()),
              environment.getWasmVtableTypeName(interfaceTypeLayout.getTypeDeclaration()),
              environment.getWasmInterfaceVtableGlobalName(
                  interfaceTypeLayout.getTypeDeclaration(), wasmTypeLayout.getTypeDeclaration())));
      superInterfaceTypeLayout = superInterfaceTypeLayout.getWasmSupertypeLayout();
    }
  }

  /**
   * Creates and initializes the vtable for {@code implementedType} with the methods in {@code
   * methodDescriptors}.
   *
   * <p>This is used to initialize both class vtables and interface vtables. Each concrete class
   * will have a class vtable to implement the dynamic class method dispatch and one vtable for each
   * interface it implements to implement interface dispatch.
   */
  private void emitVtableInitialization(
      TypeDeclaration implementedType, Collection<MethodDescriptor> methodDescriptors) {
    builder.newLine();
    // Create an instance of the vtable for the type initializing it with the methods that are
    // passed in methodDescriptors.
    builder.append(format("(struct.new %s", environment.getWasmVtableTypeName(implementedType)));

    builder.indent();
    if (environment.isCustomDescriptorsJsInteropEnabled() && !implementedType.isInterface()) {
      builder.newLine();

      // For classes, the first field of the vtable for JsTypes is the JS prototype.
      var prototypeOwner = getOwnerOfJsPrototype(environment.getWasmTypeLayout(implementedType));
      if (prototypeOwner != null) {
        builder.append(
            format("(global.get %s)", environment.getJsPrototypeGlobalName(prototypeOwner)));
      } else {
        builder.append("(ref.null extern)");
      }
    }
    methodDescriptors.forEach(
        m -> {
          builder.newLine();
          builder.append(format("(ref.func %s)", environment.getMethodImplementationName(m)));
        });
    builder.unindent();
    builder.newLine();
    builder.append(")");
  }

  public void emitItableInterfaceGetter(String methodName, String fieldName) {
    builder.newLine();
    builder.append(
        format(
            "(func %s (param $object (ref null $java.lang.Object)) (result (ref null struct)) ",
            methodName));
    builder.indent();
    builder.newLine();
    if (fieldName == null) {
      // There is no need to assign a field to interfaces that are not implemented by any class. In
      // that case just return null to comply with the semantics of casts and instanceofs.
      builder.append("(ref.null struct)");
    } else {
      builder.append(
          format(
              "(struct.get $itable %s (struct.get $java.lang.Object $itable (local.get $object)))",
              fieldName));
    }
    builder.unindent();
    builder.newLine();
    builder.append(")");
  }

  /**
   * Returns the type that owns the JavaScript prototype for this type. It might be itself or a
   * superclass.
   *
   * <p>Returns null if the type is represented as a JS primitive.
   */
  @Nullable
  private static TypeDeclaration getOwnerOfJsPrototype(WasmTypeLayout wasmTypeLayout) {
    checkNotNull(wasmTypeLayout);
    TypeDeclaration typeDeclaration = wasmTypeLayout.getTypeDeclaration();
    if (TypeDescriptors.isBoxedTypeAsJsPrimitives(typeDeclaration.toDescriptor())) {
      // Types represented as JS primitives are converted in Object.toJs and never escape to JS as
      // Wasm structs. Leaving their vtable prototype as null avoids referencing the imported
      // Object prototype global, which blocks Binaryen Precompute constant folding of String
      // literals.
      // TODO(b/592346138): Remove this workaround once Binaryen Precompute handles struct fields
      // initialized from imported globals.
      return null;
    }
    if (hasOwnWasmJsPrototype(typeDeclaration)) {
      return typeDeclaration;
    }
    return getOwnerOfJsPrototype(wasmTypeLayout.getWasmSupertypeLayout());
  }

  /**
   * Emits a Wasm struct using nominal inheritance with an optional descriptor or describes clause.
   */
  private void emitWasmStruct(
      Type type,
      Function<DeclaredTypeDescriptor, String> structNamer,
      String descriptorClause,
      Runnable fieldsRenderer) {
    if (!environment.isCustomDescriptorsEnabled()) {
      descriptorClause = null;
    }

    WasmTypeLayout wasmType = environment.getWasmTypeLayout(type.getDeclaration());
    boolean hasSuperType = wasmType.getWasmSupertypeLayout() != null;
    builder.newLine();
    builder.append(String.format("(type %s (sub ", structNamer.apply(type.getTypeDescriptor())));
    if (hasSuperType) {
      builder.append(
          format("%s ", structNamer.apply(wasmType.getWasmSupertypeLayout().getTypeDescriptor())));
    }
    if (descriptorClause != null) {
      builder.append("(");
      builder.append(descriptorClause);
      builder.append(") ");
    }
    builder.append("(struct");
    builder.indent();
    fieldsRenderer.run();

    builder.newLine();
    builder.append(")");
    builder.append(")");
    builder.unindent();
    builder.newLine();
    builder.append(")");
  }

  void emitWasmArrayType(ArrayTypeDescriptor arrayTypeDescriptor) {
    String wasmArrayTypeName = environment.getWasmTypeName(arrayTypeDescriptor);
    builder.newLine();
    builder.append(
        format(
            "(type %s (array (mut %s)))",
            wasmArrayTypeName,
            environment.getWasmFieldType(arrayTypeDescriptor.getComponentTypeDescriptor())));
  }

  void emitEmptyArraySingleton(ArrayTypeDescriptor arrayTypeDescriptor) {
    String wasmArrayTypeName = environment.getWasmTypeName(arrayTypeDescriptor);
    // Emit a global empty array singleton to avoid allocating empty arrays. */
    builder.newLine();
    builder.append(
        format(
            "(global %s (ref %s)",
            environment.getWasmEmptyArrayGlobalName(arrayTypeDescriptor), wasmArrayTypeName));
    builder.indent();
    builder.newLine();
    builder.append(format("(array.new_default %s (i32.const 0))", wasmArrayTypeName));
    builder.unindent();
    builder.newLine();
    builder.append(")");
    builder.newLine();
  }

  /**
   * Iterate through all the types in the library, supertypes first, calling the emitter for each of
   * them.
   */
  void emitForEachType(Library library, Consumer<Type> emitter) {
    library
        .streamTypes()
        // Emit the types supertypes first.
        .sorted(Comparator.comparingInt(t -> t.getDeclaration().getTypeHierarchyDepth()))
        .forEach(emitter);
  }
}
