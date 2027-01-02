/*
 * SPDX-FileCopyrightText: Bruno Pacheco
 *
 * SPDX-License-Identifier: Apache-2.0
 */
package io.github.brunopacheco1.praecepta.quarkus4.deployment;

import java.lang.constant.ClassDesc;
import java.lang.constant.ConstantDescs;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;

import io.github.brunopacheco1.praecepta.engine.feel.ExternalFunctions;
import io.github.brunopacheco1.praecepta.quarkus4.deployment.ExternalFunctionMethods.Found;
import io.quarkus.gizmo2.Const;
import io.quarkus.gizmo2.Expr;
import io.quarkus.gizmo2.creator.BlockCreator;
import io.quarkus.gizmo2.creator.LambdaCreator;
import io.quarkus.gizmo2.desc.MethodDesc;

/**
 * Writes the bytecode that calls the Java functions listed, as the build plugins write {@code PraeceptaFunctions} in Java: each
 * function is a lambda that calls its method directly. Nothing in the application finds a method by its name.
 */
final class ExternalFunctionCalls {

    private static final MethodDesc BUILDER = MethodDesc.of(ExternalFunctions.class, "builder", ExternalFunctions.Builder.class);
    private static final MethodDesc ADD = MethodDesc.of(ExternalFunctions.Builder.class, "add", ExternalFunctions.Builder.class, String.class,
            ExternalFunctions.Call.class);
    private static final MethodDesc BUILD = MethodDesc.of(ExternalFunctions.Builder.class, "build", ExternalFunctions.class);

    /** The class of a primitive type's values as objects, which the engine converts an argument to. */
    private static final Map<ClassDesc, ClassDesc> WRAPPERS = Map.of(ConstantDescs.CD_boolean, ConstantDescs.CD_Boolean,
            ConstantDescs.CD_byte, ConstantDescs.CD_Byte, ConstantDescs.CD_short, ConstantDescs.CD_Short,
            ConstantDescs.CD_char, ConstantDescs.CD_Character, ConstantDescs.CD_int, ConstantDescs.CD_Integer,
            ConstantDescs.CD_long, ConstantDescs.CD_Long, ConstantDescs.CD_float, ConstantDescs.CD_Float,
            ConstantDescs.CD_double, ConstantDescs.CD_Double);

    private ExternalFunctionCalls() {
    }

    /** Writes the code that makes an {@link ExternalFunctions} of the functions, and gives it. */
    static Expr write(BlockCreator code, List<Found> functions) {
        var builder = code.localVar("builder", code.invokeStatic(BUILDER));
        for (var function : functions) {
            var call = code.localVar("call", code.lambda(ExternalFunctions.Call.class, lambda -> write(lambda, function.method())));
            code.invokeVirtual(ADD, builder, Const.of(function.function().toString()), call);
        }
        return code.localVar("functions", code.invokeVirtual(BUILD, builder));
    }

    /** {@code arguments -> Fraud.score((String) arguments[0], (int) arguments[1])}. */
    private static void write(LambdaCreator lambda, MethodDesc method) {
        var given = lambda.parameter("arguments", 0);
        lambda.body(body -> {
            var arguments = new ArrayList<Expr>();
            for (var type : method.parameterTypes()) {
                var argument = given.elem(arguments.size());
                var wrapper = WRAPPERS.get(type);
                arguments.add(body.localVar("argument" + arguments.size(),
                        wrapper == null ? body.cast(argument, type) : body.unbox(body.cast(argument, wrapper))));
            }
            var result = body.localVar("result", body.invokeStatic(method, arguments));
            body.return_(method.returnType().isPrimitive() ? body.box(result) : result);
        });
    }
}
