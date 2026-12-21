// Parses an expression with a custom function and operator, then evaluates it over 100 variable
// values, the given number of times. Only + - * / are used, so the sum is the same on every Java
// implementation; Math.sin or Math.pow may differ in the last bit.

import net.objecthunter.exp4j.Expression;
import net.objecthunter.exp4j.ExpressionBuilder;
import net.objecthunter.exp4j.function.Function;
import net.objecthunter.exp4j.operator.Operator;

public final class Exp4jLoop {
    public static void main(String[] args) {
        int iterations = Integer.parseInt(args[0]);
        Function average = new Function("avg", 2) {
            @Override
            public double apply(double... values) {
                return (values[0] + values[1]) / 2;
            }
        };
        Operator factorial = new Operator("!", 1, true, Operator.PRECEDENCE_POWER + 1) {
            @Override
            public double apply(double... values) {
                double result = 1;
                for (int i = 2; i <= (int) values[0]; i++) {
                    result *= i;
                }
                return result;
            }
        };
        double sum = 0;
        for (int k = 0; k < iterations; k++) {
            Expression expression = new ExpressionBuilder("3 * x - 2 / (y + 2) + avg(x, y) * 4!")
                    .variables("x", "y")
                    .function(average)
                    .operator(factorial)
                    .build();
            for (int i = 0; i < 100; i++) {
                sum += expression.setVariable("x", i).setVariable("y", i % 9).evaluate();
            }
        }
        System.out.println(sum);
    }
}
