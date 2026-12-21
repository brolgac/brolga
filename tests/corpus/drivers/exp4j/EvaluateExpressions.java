// Builds and evaluates fixed expressions, including a custom function and operator.

import net.objecthunter.exp4j.Expression;
import net.objecthunter.exp4j.ExpressionBuilder;
import net.objecthunter.exp4j.function.Function;
import net.objecthunter.exp4j.operator.Operator;

public final class EvaluateExpressions {
    public static void main(String[] args) {
        Expression e = new ExpressionBuilder("3 * sin(y) - 2 / (x - 2)")
                .variables("x", "y")
                .build()
                .setVariable("x", 2.3)
                .setVariable("y", 3.14);
        System.out.println(e.evaluate());

        System.out.println(new ExpressionBuilder("2^10 + 7 % 3 - -4").build().evaluate());

        Function logb = new Function("logb", 2) {
            @Override
            public double apply(double... values) {
                return Math.log(values[0]) / Math.log(values[1]);
            }
        };
        System.out.println(new ExpressionBuilder("logb(8, 2)").function(logb).build().evaluate());

        Operator factorial = new Operator("!", 1, true, Operator.PRECEDENCE_POWER + 1) {
            @Override
            public double apply(double... values) {
                int n = (int) values[0];
                double result = 1;
                for (int i = 2; i <= n; i++) {
                    result *= i;
                }
                return result;
            }
        };
        System.out.println(new ExpressionBuilder("5! / 4").operator(factorial).build().evaluate());
    }
}
