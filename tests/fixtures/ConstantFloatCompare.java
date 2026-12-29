/** Constant and dynamic floating comparisons, including unordered pairs and both zeros. */
public class ConstantFloatCompare {
    static int eqF(float a, float b) { return a == b ? 1 : 0; }
    static int neF(float a, float b) { return a != b ? 1 : 0; }
    static int ltF(float a, float b) { return a < b ? 1 : 0; }
    static int leF(float a, float b) { return a <= b ? 1 : 0; }
    static int gtF(float a, float b) { return a > b ? 1 : 0; }
    static int geF(float a, float b) { return a >= b ? 1 : 0; }
    static int pairF0_0() { return (((((eqF(0.0f, 0.0f)) * 3 + neF(0.0f, 0.0f)) * 3 + ltF(0.0f, 0.0f)) * 3 + leF(0.0f, 0.0f)) * 3 + gtF(0.0f, 0.0f)) * 3 + geF(0.0f, 0.0f); }
    static int pairF0_1() { return (((((eqF(0.0f, -0.0f)) * 3 + neF(0.0f, -0.0f)) * 3 + ltF(0.0f, -0.0f)) * 3 + leF(0.0f, -0.0f)) * 3 + gtF(0.0f, -0.0f)) * 3 + geF(0.0f, -0.0f); }
    static int pairF0_2() { return (((((eqF(0.0f, 1.0f)) * 3 + neF(0.0f, 1.0f)) * 3 + ltF(0.0f, 1.0f)) * 3 + leF(0.0f, 1.0f)) * 3 + gtF(0.0f, 1.0f)) * 3 + geF(0.0f, 1.0f); }
    static int pairF0_3() { return (((((eqF(0.0f, -1.0f)) * 3 + neF(0.0f, -1.0f)) * 3 + ltF(0.0f, -1.0f)) * 3 + leF(0.0f, -1.0f)) * 3 + gtF(0.0f, -1.0f)) * 3 + geF(0.0f, -1.0f); }
    static int pairF0_4() { return (((((eqF(0.0f, Float.POSITIVE_INFINITY)) * 3 + neF(0.0f, Float.POSITIVE_INFINITY)) * 3 + ltF(0.0f, Float.POSITIVE_INFINITY)) * 3 + leF(0.0f, Float.POSITIVE_INFINITY)) * 3 + gtF(0.0f, Float.POSITIVE_INFINITY)) * 3 + geF(0.0f, Float.POSITIVE_INFINITY); }
    static int pairF0_5() { return (((((eqF(0.0f, Float.NEGATIVE_INFINITY)) * 3 + neF(0.0f, Float.NEGATIVE_INFINITY)) * 3 + ltF(0.0f, Float.NEGATIVE_INFINITY)) * 3 + leF(0.0f, Float.NEGATIVE_INFINITY)) * 3 + gtF(0.0f, Float.NEGATIVE_INFINITY)) * 3 + geF(0.0f, Float.NEGATIVE_INFINITY); }
    static int pairF0_6() { return (((((eqF(0.0f, Float.NaN)) * 3 + neF(0.0f, Float.NaN)) * 3 + ltF(0.0f, Float.NaN)) * 3 + leF(0.0f, Float.NaN)) * 3 + gtF(0.0f, Float.NaN)) * 3 + geF(0.0f, Float.NaN); }
    static int pairF0_7() { return (((((eqF(0.0f, 0x1.0p-149f)) * 3 + neF(0.0f, 0x1.0p-149f)) * 3 + ltF(0.0f, 0x1.0p-149f)) * 3 + leF(0.0f, 0x1.0p-149f)) * 3 + gtF(0.0f, 0x1.0p-149f)) * 3 + geF(0.0f, 0x1.0p-149f); }
    static int pairF0_8() { return (((((eqF(0.0f, -0x1.0p-149f)) * 3 + neF(0.0f, -0x1.0p-149f)) * 3 + ltF(0.0f, -0x1.0p-149f)) * 3 + leF(0.0f, -0x1.0p-149f)) * 3 + gtF(0.0f, -0x1.0p-149f)) * 3 + geF(0.0f, -0x1.0p-149f); }
    static int pairF1_0() { return (((((eqF(-0.0f, 0.0f)) * 3 + neF(-0.0f, 0.0f)) * 3 + ltF(-0.0f, 0.0f)) * 3 + leF(-0.0f, 0.0f)) * 3 + gtF(-0.0f, 0.0f)) * 3 + geF(-0.0f, 0.0f); }
    static int pairF1_1() { return (((((eqF(-0.0f, -0.0f)) * 3 + neF(-0.0f, -0.0f)) * 3 + ltF(-0.0f, -0.0f)) * 3 + leF(-0.0f, -0.0f)) * 3 + gtF(-0.0f, -0.0f)) * 3 + geF(-0.0f, -0.0f); }
    static int pairF1_2() { return (((((eqF(-0.0f, 1.0f)) * 3 + neF(-0.0f, 1.0f)) * 3 + ltF(-0.0f, 1.0f)) * 3 + leF(-0.0f, 1.0f)) * 3 + gtF(-0.0f, 1.0f)) * 3 + geF(-0.0f, 1.0f); }
    static int pairF1_3() { return (((((eqF(-0.0f, -1.0f)) * 3 + neF(-0.0f, -1.0f)) * 3 + ltF(-0.0f, -1.0f)) * 3 + leF(-0.0f, -1.0f)) * 3 + gtF(-0.0f, -1.0f)) * 3 + geF(-0.0f, -1.0f); }
    static int pairF1_4() { return (((((eqF(-0.0f, Float.POSITIVE_INFINITY)) * 3 + neF(-0.0f, Float.POSITIVE_INFINITY)) * 3 + ltF(-0.0f, Float.POSITIVE_INFINITY)) * 3 + leF(-0.0f, Float.POSITIVE_INFINITY)) * 3 + gtF(-0.0f, Float.POSITIVE_INFINITY)) * 3 + geF(-0.0f, Float.POSITIVE_INFINITY); }
    static int pairF1_5() { return (((((eqF(-0.0f, Float.NEGATIVE_INFINITY)) * 3 + neF(-0.0f, Float.NEGATIVE_INFINITY)) * 3 + ltF(-0.0f, Float.NEGATIVE_INFINITY)) * 3 + leF(-0.0f, Float.NEGATIVE_INFINITY)) * 3 + gtF(-0.0f, Float.NEGATIVE_INFINITY)) * 3 + geF(-0.0f, Float.NEGATIVE_INFINITY); }
    static int pairF1_6() { return (((((eqF(-0.0f, Float.NaN)) * 3 + neF(-0.0f, Float.NaN)) * 3 + ltF(-0.0f, Float.NaN)) * 3 + leF(-0.0f, Float.NaN)) * 3 + gtF(-0.0f, Float.NaN)) * 3 + geF(-0.0f, Float.NaN); }
    static int pairF1_7() { return (((((eqF(-0.0f, 0x1.0p-149f)) * 3 + neF(-0.0f, 0x1.0p-149f)) * 3 + ltF(-0.0f, 0x1.0p-149f)) * 3 + leF(-0.0f, 0x1.0p-149f)) * 3 + gtF(-0.0f, 0x1.0p-149f)) * 3 + geF(-0.0f, 0x1.0p-149f); }
    static int pairF1_8() { return (((((eqF(-0.0f, -0x1.0p-149f)) * 3 + neF(-0.0f, -0x1.0p-149f)) * 3 + ltF(-0.0f, -0x1.0p-149f)) * 3 + leF(-0.0f, -0x1.0p-149f)) * 3 + gtF(-0.0f, -0x1.0p-149f)) * 3 + geF(-0.0f, -0x1.0p-149f); }
    static int pairF2_0() { return (((((eqF(1.0f, 0.0f)) * 3 + neF(1.0f, 0.0f)) * 3 + ltF(1.0f, 0.0f)) * 3 + leF(1.0f, 0.0f)) * 3 + gtF(1.0f, 0.0f)) * 3 + geF(1.0f, 0.0f); }
    static int pairF2_1() { return (((((eqF(1.0f, -0.0f)) * 3 + neF(1.0f, -0.0f)) * 3 + ltF(1.0f, -0.0f)) * 3 + leF(1.0f, -0.0f)) * 3 + gtF(1.0f, -0.0f)) * 3 + geF(1.0f, -0.0f); }
    static int pairF2_2() { return (((((eqF(1.0f, 1.0f)) * 3 + neF(1.0f, 1.0f)) * 3 + ltF(1.0f, 1.0f)) * 3 + leF(1.0f, 1.0f)) * 3 + gtF(1.0f, 1.0f)) * 3 + geF(1.0f, 1.0f); }
    static int pairF2_3() { return (((((eqF(1.0f, -1.0f)) * 3 + neF(1.0f, -1.0f)) * 3 + ltF(1.0f, -1.0f)) * 3 + leF(1.0f, -1.0f)) * 3 + gtF(1.0f, -1.0f)) * 3 + geF(1.0f, -1.0f); }
    static int pairF2_4() { return (((((eqF(1.0f, Float.POSITIVE_INFINITY)) * 3 + neF(1.0f, Float.POSITIVE_INFINITY)) * 3 + ltF(1.0f, Float.POSITIVE_INFINITY)) * 3 + leF(1.0f, Float.POSITIVE_INFINITY)) * 3 + gtF(1.0f, Float.POSITIVE_INFINITY)) * 3 + geF(1.0f, Float.POSITIVE_INFINITY); }
    static int pairF2_5() { return (((((eqF(1.0f, Float.NEGATIVE_INFINITY)) * 3 + neF(1.0f, Float.NEGATIVE_INFINITY)) * 3 + ltF(1.0f, Float.NEGATIVE_INFINITY)) * 3 + leF(1.0f, Float.NEGATIVE_INFINITY)) * 3 + gtF(1.0f, Float.NEGATIVE_INFINITY)) * 3 + geF(1.0f, Float.NEGATIVE_INFINITY); }
    static int pairF2_6() { return (((((eqF(1.0f, Float.NaN)) * 3 + neF(1.0f, Float.NaN)) * 3 + ltF(1.0f, Float.NaN)) * 3 + leF(1.0f, Float.NaN)) * 3 + gtF(1.0f, Float.NaN)) * 3 + geF(1.0f, Float.NaN); }
    static int pairF2_7() { return (((((eqF(1.0f, 0x1.0p-149f)) * 3 + neF(1.0f, 0x1.0p-149f)) * 3 + ltF(1.0f, 0x1.0p-149f)) * 3 + leF(1.0f, 0x1.0p-149f)) * 3 + gtF(1.0f, 0x1.0p-149f)) * 3 + geF(1.0f, 0x1.0p-149f); }
    static int pairF2_8() { return (((((eqF(1.0f, -0x1.0p-149f)) * 3 + neF(1.0f, -0x1.0p-149f)) * 3 + ltF(1.0f, -0x1.0p-149f)) * 3 + leF(1.0f, -0x1.0p-149f)) * 3 + gtF(1.0f, -0x1.0p-149f)) * 3 + geF(1.0f, -0x1.0p-149f); }
    static int pairF3_0() { return (((((eqF(-1.0f, 0.0f)) * 3 + neF(-1.0f, 0.0f)) * 3 + ltF(-1.0f, 0.0f)) * 3 + leF(-1.0f, 0.0f)) * 3 + gtF(-1.0f, 0.0f)) * 3 + geF(-1.0f, 0.0f); }
    static int pairF3_1() { return (((((eqF(-1.0f, -0.0f)) * 3 + neF(-1.0f, -0.0f)) * 3 + ltF(-1.0f, -0.0f)) * 3 + leF(-1.0f, -0.0f)) * 3 + gtF(-1.0f, -0.0f)) * 3 + geF(-1.0f, -0.0f); }
    static int pairF3_2() { return (((((eqF(-1.0f, 1.0f)) * 3 + neF(-1.0f, 1.0f)) * 3 + ltF(-1.0f, 1.0f)) * 3 + leF(-1.0f, 1.0f)) * 3 + gtF(-1.0f, 1.0f)) * 3 + geF(-1.0f, 1.0f); }
    static int pairF3_3() { return (((((eqF(-1.0f, -1.0f)) * 3 + neF(-1.0f, -1.0f)) * 3 + ltF(-1.0f, -1.0f)) * 3 + leF(-1.0f, -1.0f)) * 3 + gtF(-1.0f, -1.0f)) * 3 + geF(-1.0f, -1.0f); }
    static int pairF3_4() { return (((((eqF(-1.0f, Float.POSITIVE_INFINITY)) * 3 + neF(-1.0f, Float.POSITIVE_INFINITY)) * 3 + ltF(-1.0f, Float.POSITIVE_INFINITY)) * 3 + leF(-1.0f, Float.POSITIVE_INFINITY)) * 3 + gtF(-1.0f, Float.POSITIVE_INFINITY)) * 3 + geF(-1.0f, Float.POSITIVE_INFINITY); }
    static int pairF3_5() { return (((((eqF(-1.0f, Float.NEGATIVE_INFINITY)) * 3 + neF(-1.0f, Float.NEGATIVE_INFINITY)) * 3 + ltF(-1.0f, Float.NEGATIVE_INFINITY)) * 3 + leF(-1.0f, Float.NEGATIVE_INFINITY)) * 3 + gtF(-1.0f, Float.NEGATIVE_INFINITY)) * 3 + geF(-1.0f, Float.NEGATIVE_INFINITY); }
    static int pairF3_6() { return (((((eqF(-1.0f, Float.NaN)) * 3 + neF(-1.0f, Float.NaN)) * 3 + ltF(-1.0f, Float.NaN)) * 3 + leF(-1.0f, Float.NaN)) * 3 + gtF(-1.0f, Float.NaN)) * 3 + geF(-1.0f, Float.NaN); }
    static int pairF3_7() { return (((((eqF(-1.0f, 0x1.0p-149f)) * 3 + neF(-1.0f, 0x1.0p-149f)) * 3 + ltF(-1.0f, 0x1.0p-149f)) * 3 + leF(-1.0f, 0x1.0p-149f)) * 3 + gtF(-1.0f, 0x1.0p-149f)) * 3 + geF(-1.0f, 0x1.0p-149f); }
    static int pairF3_8() { return (((((eqF(-1.0f, -0x1.0p-149f)) * 3 + neF(-1.0f, -0x1.0p-149f)) * 3 + ltF(-1.0f, -0x1.0p-149f)) * 3 + leF(-1.0f, -0x1.0p-149f)) * 3 + gtF(-1.0f, -0x1.0p-149f)) * 3 + geF(-1.0f, -0x1.0p-149f); }
    static int pairF4_0() { return (((((eqF(Float.POSITIVE_INFINITY, 0.0f)) * 3 + neF(Float.POSITIVE_INFINITY, 0.0f)) * 3 + ltF(Float.POSITIVE_INFINITY, 0.0f)) * 3 + leF(Float.POSITIVE_INFINITY, 0.0f)) * 3 + gtF(Float.POSITIVE_INFINITY, 0.0f)) * 3 + geF(Float.POSITIVE_INFINITY, 0.0f); }
    static int pairF4_1() { return (((((eqF(Float.POSITIVE_INFINITY, -0.0f)) * 3 + neF(Float.POSITIVE_INFINITY, -0.0f)) * 3 + ltF(Float.POSITIVE_INFINITY, -0.0f)) * 3 + leF(Float.POSITIVE_INFINITY, -0.0f)) * 3 + gtF(Float.POSITIVE_INFINITY, -0.0f)) * 3 + geF(Float.POSITIVE_INFINITY, -0.0f); }
    static int pairF4_2() { return (((((eqF(Float.POSITIVE_INFINITY, 1.0f)) * 3 + neF(Float.POSITIVE_INFINITY, 1.0f)) * 3 + ltF(Float.POSITIVE_INFINITY, 1.0f)) * 3 + leF(Float.POSITIVE_INFINITY, 1.0f)) * 3 + gtF(Float.POSITIVE_INFINITY, 1.0f)) * 3 + geF(Float.POSITIVE_INFINITY, 1.0f); }
    static int pairF4_3() { return (((((eqF(Float.POSITIVE_INFINITY, -1.0f)) * 3 + neF(Float.POSITIVE_INFINITY, -1.0f)) * 3 + ltF(Float.POSITIVE_INFINITY, -1.0f)) * 3 + leF(Float.POSITIVE_INFINITY, -1.0f)) * 3 + gtF(Float.POSITIVE_INFINITY, -1.0f)) * 3 + geF(Float.POSITIVE_INFINITY, -1.0f); }
    static int pairF4_4() { return (((((eqF(Float.POSITIVE_INFINITY, Float.POSITIVE_INFINITY)) * 3 + neF(Float.POSITIVE_INFINITY, Float.POSITIVE_INFINITY)) * 3 + ltF(Float.POSITIVE_INFINITY, Float.POSITIVE_INFINITY)) * 3 + leF(Float.POSITIVE_INFINITY, Float.POSITIVE_INFINITY)) * 3 + gtF(Float.POSITIVE_INFINITY, Float.POSITIVE_INFINITY)) * 3 + geF(Float.POSITIVE_INFINITY, Float.POSITIVE_INFINITY); }
    static int pairF4_5() { return (((((eqF(Float.POSITIVE_INFINITY, Float.NEGATIVE_INFINITY)) * 3 + neF(Float.POSITIVE_INFINITY, Float.NEGATIVE_INFINITY)) * 3 + ltF(Float.POSITIVE_INFINITY, Float.NEGATIVE_INFINITY)) * 3 + leF(Float.POSITIVE_INFINITY, Float.NEGATIVE_INFINITY)) * 3 + gtF(Float.POSITIVE_INFINITY, Float.NEGATIVE_INFINITY)) * 3 + geF(Float.POSITIVE_INFINITY, Float.NEGATIVE_INFINITY); }
    static int pairF4_6() { return (((((eqF(Float.POSITIVE_INFINITY, Float.NaN)) * 3 + neF(Float.POSITIVE_INFINITY, Float.NaN)) * 3 + ltF(Float.POSITIVE_INFINITY, Float.NaN)) * 3 + leF(Float.POSITIVE_INFINITY, Float.NaN)) * 3 + gtF(Float.POSITIVE_INFINITY, Float.NaN)) * 3 + geF(Float.POSITIVE_INFINITY, Float.NaN); }
    static int pairF4_7() { return (((((eqF(Float.POSITIVE_INFINITY, 0x1.0p-149f)) * 3 + neF(Float.POSITIVE_INFINITY, 0x1.0p-149f)) * 3 + ltF(Float.POSITIVE_INFINITY, 0x1.0p-149f)) * 3 + leF(Float.POSITIVE_INFINITY, 0x1.0p-149f)) * 3 + gtF(Float.POSITIVE_INFINITY, 0x1.0p-149f)) * 3 + geF(Float.POSITIVE_INFINITY, 0x1.0p-149f); }
    static int pairF4_8() { return (((((eqF(Float.POSITIVE_INFINITY, -0x1.0p-149f)) * 3 + neF(Float.POSITIVE_INFINITY, -0x1.0p-149f)) * 3 + ltF(Float.POSITIVE_INFINITY, -0x1.0p-149f)) * 3 + leF(Float.POSITIVE_INFINITY, -0x1.0p-149f)) * 3 + gtF(Float.POSITIVE_INFINITY, -0x1.0p-149f)) * 3 + geF(Float.POSITIVE_INFINITY, -0x1.0p-149f); }
    static int pairF5_0() { return (((((eqF(Float.NEGATIVE_INFINITY, 0.0f)) * 3 + neF(Float.NEGATIVE_INFINITY, 0.0f)) * 3 + ltF(Float.NEGATIVE_INFINITY, 0.0f)) * 3 + leF(Float.NEGATIVE_INFINITY, 0.0f)) * 3 + gtF(Float.NEGATIVE_INFINITY, 0.0f)) * 3 + geF(Float.NEGATIVE_INFINITY, 0.0f); }
    static int pairF5_1() { return (((((eqF(Float.NEGATIVE_INFINITY, -0.0f)) * 3 + neF(Float.NEGATIVE_INFINITY, -0.0f)) * 3 + ltF(Float.NEGATIVE_INFINITY, -0.0f)) * 3 + leF(Float.NEGATIVE_INFINITY, -0.0f)) * 3 + gtF(Float.NEGATIVE_INFINITY, -0.0f)) * 3 + geF(Float.NEGATIVE_INFINITY, -0.0f); }
    static int pairF5_2() { return (((((eqF(Float.NEGATIVE_INFINITY, 1.0f)) * 3 + neF(Float.NEGATIVE_INFINITY, 1.0f)) * 3 + ltF(Float.NEGATIVE_INFINITY, 1.0f)) * 3 + leF(Float.NEGATIVE_INFINITY, 1.0f)) * 3 + gtF(Float.NEGATIVE_INFINITY, 1.0f)) * 3 + geF(Float.NEGATIVE_INFINITY, 1.0f); }
    static int pairF5_3() { return (((((eqF(Float.NEGATIVE_INFINITY, -1.0f)) * 3 + neF(Float.NEGATIVE_INFINITY, -1.0f)) * 3 + ltF(Float.NEGATIVE_INFINITY, -1.0f)) * 3 + leF(Float.NEGATIVE_INFINITY, -1.0f)) * 3 + gtF(Float.NEGATIVE_INFINITY, -1.0f)) * 3 + geF(Float.NEGATIVE_INFINITY, -1.0f); }
    static int pairF5_4() { return (((((eqF(Float.NEGATIVE_INFINITY, Float.POSITIVE_INFINITY)) * 3 + neF(Float.NEGATIVE_INFINITY, Float.POSITIVE_INFINITY)) * 3 + ltF(Float.NEGATIVE_INFINITY, Float.POSITIVE_INFINITY)) * 3 + leF(Float.NEGATIVE_INFINITY, Float.POSITIVE_INFINITY)) * 3 + gtF(Float.NEGATIVE_INFINITY, Float.POSITIVE_INFINITY)) * 3 + geF(Float.NEGATIVE_INFINITY, Float.POSITIVE_INFINITY); }
    static int pairF5_5() { return (((((eqF(Float.NEGATIVE_INFINITY, Float.NEGATIVE_INFINITY)) * 3 + neF(Float.NEGATIVE_INFINITY, Float.NEGATIVE_INFINITY)) * 3 + ltF(Float.NEGATIVE_INFINITY, Float.NEGATIVE_INFINITY)) * 3 + leF(Float.NEGATIVE_INFINITY, Float.NEGATIVE_INFINITY)) * 3 + gtF(Float.NEGATIVE_INFINITY, Float.NEGATIVE_INFINITY)) * 3 + geF(Float.NEGATIVE_INFINITY, Float.NEGATIVE_INFINITY); }
    static int pairF5_6() { return (((((eqF(Float.NEGATIVE_INFINITY, Float.NaN)) * 3 + neF(Float.NEGATIVE_INFINITY, Float.NaN)) * 3 + ltF(Float.NEGATIVE_INFINITY, Float.NaN)) * 3 + leF(Float.NEGATIVE_INFINITY, Float.NaN)) * 3 + gtF(Float.NEGATIVE_INFINITY, Float.NaN)) * 3 + geF(Float.NEGATIVE_INFINITY, Float.NaN); }
    static int pairF5_7() { return (((((eqF(Float.NEGATIVE_INFINITY, 0x1.0p-149f)) * 3 + neF(Float.NEGATIVE_INFINITY, 0x1.0p-149f)) * 3 + ltF(Float.NEGATIVE_INFINITY, 0x1.0p-149f)) * 3 + leF(Float.NEGATIVE_INFINITY, 0x1.0p-149f)) * 3 + gtF(Float.NEGATIVE_INFINITY, 0x1.0p-149f)) * 3 + geF(Float.NEGATIVE_INFINITY, 0x1.0p-149f); }
    static int pairF5_8() { return (((((eqF(Float.NEGATIVE_INFINITY, -0x1.0p-149f)) * 3 + neF(Float.NEGATIVE_INFINITY, -0x1.0p-149f)) * 3 + ltF(Float.NEGATIVE_INFINITY, -0x1.0p-149f)) * 3 + leF(Float.NEGATIVE_INFINITY, -0x1.0p-149f)) * 3 + gtF(Float.NEGATIVE_INFINITY, -0x1.0p-149f)) * 3 + geF(Float.NEGATIVE_INFINITY, -0x1.0p-149f); }
    static int pairF6_0() { return (((((eqF(Float.NaN, 0.0f)) * 3 + neF(Float.NaN, 0.0f)) * 3 + ltF(Float.NaN, 0.0f)) * 3 + leF(Float.NaN, 0.0f)) * 3 + gtF(Float.NaN, 0.0f)) * 3 + geF(Float.NaN, 0.0f); }
    static int pairF6_1() { return (((((eqF(Float.NaN, -0.0f)) * 3 + neF(Float.NaN, -0.0f)) * 3 + ltF(Float.NaN, -0.0f)) * 3 + leF(Float.NaN, -0.0f)) * 3 + gtF(Float.NaN, -0.0f)) * 3 + geF(Float.NaN, -0.0f); }
    static int pairF6_2() { return (((((eqF(Float.NaN, 1.0f)) * 3 + neF(Float.NaN, 1.0f)) * 3 + ltF(Float.NaN, 1.0f)) * 3 + leF(Float.NaN, 1.0f)) * 3 + gtF(Float.NaN, 1.0f)) * 3 + geF(Float.NaN, 1.0f); }
    static int pairF6_3() { return (((((eqF(Float.NaN, -1.0f)) * 3 + neF(Float.NaN, -1.0f)) * 3 + ltF(Float.NaN, -1.0f)) * 3 + leF(Float.NaN, -1.0f)) * 3 + gtF(Float.NaN, -1.0f)) * 3 + geF(Float.NaN, -1.0f); }
    static int pairF6_4() { return (((((eqF(Float.NaN, Float.POSITIVE_INFINITY)) * 3 + neF(Float.NaN, Float.POSITIVE_INFINITY)) * 3 + ltF(Float.NaN, Float.POSITIVE_INFINITY)) * 3 + leF(Float.NaN, Float.POSITIVE_INFINITY)) * 3 + gtF(Float.NaN, Float.POSITIVE_INFINITY)) * 3 + geF(Float.NaN, Float.POSITIVE_INFINITY); }
    static int pairF6_5() { return (((((eqF(Float.NaN, Float.NEGATIVE_INFINITY)) * 3 + neF(Float.NaN, Float.NEGATIVE_INFINITY)) * 3 + ltF(Float.NaN, Float.NEGATIVE_INFINITY)) * 3 + leF(Float.NaN, Float.NEGATIVE_INFINITY)) * 3 + gtF(Float.NaN, Float.NEGATIVE_INFINITY)) * 3 + geF(Float.NaN, Float.NEGATIVE_INFINITY); }
    static int pairF6_6() { return (((((eqF(Float.NaN, Float.NaN)) * 3 + neF(Float.NaN, Float.NaN)) * 3 + ltF(Float.NaN, Float.NaN)) * 3 + leF(Float.NaN, Float.NaN)) * 3 + gtF(Float.NaN, Float.NaN)) * 3 + geF(Float.NaN, Float.NaN); }
    static int pairF6_7() { return (((((eqF(Float.NaN, 0x1.0p-149f)) * 3 + neF(Float.NaN, 0x1.0p-149f)) * 3 + ltF(Float.NaN, 0x1.0p-149f)) * 3 + leF(Float.NaN, 0x1.0p-149f)) * 3 + gtF(Float.NaN, 0x1.0p-149f)) * 3 + geF(Float.NaN, 0x1.0p-149f); }
    static int pairF6_8() { return (((((eqF(Float.NaN, -0x1.0p-149f)) * 3 + neF(Float.NaN, -0x1.0p-149f)) * 3 + ltF(Float.NaN, -0x1.0p-149f)) * 3 + leF(Float.NaN, -0x1.0p-149f)) * 3 + gtF(Float.NaN, -0x1.0p-149f)) * 3 + geF(Float.NaN, -0x1.0p-149f); }
    static int pairF7_0() { return (((((eqF(0x1.0p-149f, 0.0f)) * 3 + neF(0x1.0p-149f, 0.0f)) * 3 + ltF(0x1.0p-149f, 0.0f)) * 3 + leF(0x1.0p-149f, 0.0f)) * 3 + gtF(0x1.0p-149f, 0.0f)) * 3 + geF(0x1.0p-149f, 0.0f); }
    static int pairF7_1() { return (((((eqF(0x1.0p-149f, -0.0f)) * 3 + neF(0x1.0p-149f, -0.0f)) * 3 + ltF(0x1.0p-149f, -0.0f)) * 3 + leF(0x1.0p-149f, -0.0f)) * 3 + gtF(0x1.0p-149f, -0.0f)) * 3 + geF(0x1.0p-149f, -0.0f); }
    static int pairF7_2() { return (((((eqF(0x1.0p-149f, 1.0f)) * 3 + neF(0x1.0p-149f, 1.0f)) * 3 + ltF(0x1.0p-149f, 1.0f)) * 3 + leF(0x1.0p-149f, 1.0f)) * 3 + gtF(0x1.0p-149f, 1.0f)) * 3 + geF(0x1.0p-149f, 1.0f); }
    static int pairF7_3() { return (((((eqF(0x1.0p-149f, -1.0f)) * 3 + neF(0x1.0p-149f, -1.0f)) * 3 + ltF(0x1.0p-149f, -1.0f)) * 3 + leF(0x1.0p-149f, -1.0f)) * 3 + gtF(0x1.0p-149f, -1.0f)) * 3 + geF(0x1.0p-149f, -1.0f); }
    static int pairF7_4() { return (((((eqF(0x1.0p-149f, Float.POSITIVE_INFINITY)) * 3 + neF(0x1.0p-149f, Float.POSITIVE_INFINITY)) * 3 + ltF(0x1.0p-149f, Float.POSITIVE_INFINITY)) * 3 + leF(0x1.0p-149f, Float.POSITIVE_INFINITY)) * 3 + gtF(0x1.0p-149f, Float.POSITIVE_INFINITY)) * 3 + geF(0x1.0p-149f, Float.POSITIVE_INFINITY); }
    static int pairF7_5() { return (((((eqF(0x1.0p-149f, Float.NEGATIVE_INFINITY)) * 3 + neF(0x1.0p-149f, Float.NEGATIVE_INFINITY)) * 3 + ltF(0x1.0p-149f, Float.NEGATIVE_INFINITY)) * 3 + leF(0x1.0p-149f, Float.NEGATIVE_INFINITY)) * 3 + gtF(0x1.0p-149f, Float.NEGATIVE_INFINITY)) * 3 + geF(0x1.0p-149f, Float.NEGATIVE_INFINITY); }
    static int pairF7_6() { return (((((eqF(0x1.0p-149f, Float.NaN)) * 3 + neF(0x1.0p-149f, Float.NaN)) * 3 + ltF(0x1.0p-149f, Float.NaN)) * 3 + leF(0x1.0p-149f, Float.NaN)) * 3 + gtF(0x1.0p-149f, Float.NaN)) * 3 + geF(0x1.0p-149f, Float.NaN); }
    static int pairF7_7() { return (((((eqF(0x1.0p-149f, 0x1.0p-149f)) * 3 + neF(0x1.0p-149f, 0x1.0p-149f)) * 3 + ltF(0x1.0p-149f, 0x1.0p-149f)) * 3 + leF(0x1.0p-149f, 0x1.0p-149f)) * 3 + gtF(0x1.0p-149f, 0x1.0p-149f)) * 3 + geF(0x1.0p-149f, 0x1.0p-149f); }
    static int pairF7_8() { return (((((eqF(0x1.0p-149f, -0x1.0p-149f)) * 3 + neF(0x1.0p-149f, -0x1.0p-149f)) * 3 + ltF(0x1.0p-149f, -0x1.0p-149f)) * 3 + leF(0x1.0p-149f, -0x1.0p-149f)) * 3 + gtF(0x1.0p-149f, -0x1.0p-149f)) * 3 + geF(0x1.0p-149f, -0x1.0p-149f); }
    static int pairF8_0() { return (((((eqF(-0x1.0p-149f, 0.0f)) * 3 + neF(-0x1.0p-149f, 0.0f)) * 3 + ltF(-0x1.0p-149f, 0.0f)) * 3 + leF(-0x1.0p-149f, 0.0f)) * 3 + gtF(-0x1.0p-149f, 0.0f)) * 3 + geF(-0x1.0p-149f, 0.0f); }
    static int pairF8_1() { return (((((eqF(-0x1.0p-149f, -0.0f)) * 3 + neF(-0x1.0p-149f, -0.0f)) * 3 + ltF(-0x1.0p-149f, -0.0f)) * 3 + leF(-0x1.0p-149f, -0.0f)) * 3 + gtF(-0x1.0p-149f, -0.0f)) * 3 + geF(-0x1.0p-149f, -0.0f); }
    static int pairF8_2() { return (((((eqF(-0x1.0p-149f, 1.0f)) * 3 + neF(-0x1.0p-149f, 1.0f)) * 3 + ltF(-0x1.0p-149f, 1.0f)) * 3 + leF(-0x1.0p-149f, 1.0f)) * 3 + gtF(-0x1.0p-149f, 1.0f)) * 3 + geF(-0x1.0p-149f, 1.0f); }
    static int pairF8_3() { return (((((eqF(-0x1.0p-149f, -1.0f)) * 3 + neF(-0x1.0p-149f, -1.0f)) * 3 + ltF(-0x1.0p-149f, -1.0f)) * 3 + leF(-0x1.0p-149f, -1.0f)) * 3 + gtF(-0x1.0p-149f, -1.0f)) * 3 + geF(-0x1.0p-149f, -1.0f); }
    static int pairF8_4() { return (((((eqF(-0x1.0p-149f, Float.POSITIVE_INFINITY)) * 3 + neF(-0x1.0p-149f, Float.POSITIVE_INFINITY)) * 3 + ltF(-0x1.0p-149f, Float.POSITIVE_INFINITY)) * 3 + leF(-0x1.0p-149f, Float.POSITIVE_INFINITY)) * 3 + gtF(-0x1.0p-149f, Float.POSITIVE_INFINITY)) * 3 + geF(-0x1.0p-149f, Float.POSITIVE_INFINITY); }
    static int pairF8_5() { return (((((eqF(-0x1.0p-149f, Float.NEGATIVE_INFINITY)) * 3 + neF(-0x1.0p-149f, Float.NEGATIVE_INFINITY)) * 3 + ltF(-0x1.0p-149f, Float.NEGATIVE_INFINITY)) * 3 + leF(-0x1.0p-149f, Float.NEGATIVE_INFINITY)) * 3 + gtF(-0x1.0p-149f, Float.NEGATIVE_INFINITY)) * 3 + geF(-0x1.0p-149f, Float.NEGATIVE_INFINITY); }
    static int pairF8_6() { return (((((eqF(-0x1.0p-149f, Float.NaN)) * 3 + neF(-0x1.0p-149f, Float.NaN)) * 3 + ltF(-0x1.0p-149f, Float.NaN)) * 3 + leF(-0x1.0p-149f, Float.NaN)) * 3 + gtF(-0x1.0p-149f, Float.NaN)) * 3 + geF(-0x1.0p-149f, Float.NaN); }
    static int pairF8_7() { return (((((eqF(-0x1.0p-149f, 0x1.0p-149f)) * 3 + neF(-0x1.0p-149f, 0x1.0p-149f)) * 3 + ltF(-0x1.0p-149f, 0x1.0p-149f)) * 3 + leF(-0x1.0p-149f, 0x1.0p-149f)) * 3 + gtF(-0x1.0p-149f, 0x1.0p-149f)) * 3 + geF(-0x1.0p-149f, 0x1.0p-149f); }
    static int pairF8_8() { return (((((eqF(-0x1.0p-149f, -0x1.0p-149f)) * 3 + neF(-0x1.0p-149f, -0x1.0p-149f)) * 3 + ltF(-0x1.0p-149f, -0x1.0p-149f)) * 3 + leF(-0x1.0p-149f, -0x1.0p-149f)) * 3 + gtF(-0x1.0p-149f, -0x1.0p-149f)) * 3 + geF(-0x1.0p-149f, -0x1.0p-149f); }
    static int eqD(double a, double b) { return a == b ? 1 : 0; }
    static int neD(double a, double b) { return a != b ? 1 : 0; }
    static int ltD(double a, double b) { return a < b ? 1 : 0; }
    static int leD(double a, double b) { return a <= b ? 1 : 0; }
    static int gtD(double a, double b) { return a > b ? 1 : 0; }
    static int geD(double a, double b) { return a >= b ? 1 : 0; }
    static int pairD0_0() { return (((((eqD(0.0, 0.0)) * 3 + neD(0.0, 0.0)) * 3 + ltD(0.0, 0.0)) * 3 + leD(0.0, 0.0)) * 3 + gtD(0.0, 0.0)) * 3 + geD(0.0, 0.0); }
    static int pairD0_1() { return (((((eqD(0.0, -0.0)) * 3 + neD(0.0, -0.0)) * 3 + ltD(0.0, -0.0)) * 3 + leD(0.0, -0.0)) * 3 + gtD(0.0, -0.0)) * 3 + geD(0.0, -0.0); }
    static int pairD0_2() { return (((((eqD(0.0, 1.0)) * 3 + neD(0.0, 1.0)) * 3 + ltD(0.0, 1.0)) * 3 + leD(0.0, 1.0)) * 3 + gtD(0.0, 1.0)) * 3 + geD(0.0, 1.0); }
    static int pairD0_3() { return (((((eqD(0.0, -1.0)) * 3 + neD(0.0, -1.0)) * 3 + ltD(0.0, -1.0)) * 3 + leD(0.0, -1.0)) * 3 + gtD(0.0, -1.0)) * 3 + geD(0.0, -1.0); }
    static int pairD0_4() { return (((((eqD(0.0, Double.POSITIVE_INFINITY)) * 3 + neD(0.0, Double.POSITIVE_INFINITY)) * 3 + ltD(0.0, Double.POSITIVE_INFINITY)) * 3 + leD(0.0, Double.POSITIVE_INFINITY)) * 3 + gtD(0.0, Double.POSITIVE_INFINITY)) * 3 + geD(0.0, Double.POSITIVE_INFINITY); }
    static int pairD0_5() { return (((((eqD(0.0, Double.NEGATIVE_INFINITY)) * 3 + neD(0.0, Double.NEGATIVE_INFINITY)) * 3 + ltD(0.0, Double.NEGATIVE_INFINITY)) * 3 + leD(0.0, Double.NEGATIVE_INFINITY)) * 3 + gtD(0.0, Double.NEGATIVE_INFINITY)) * 3 + geD(0.0, Double.NEGATIVE_INFINITY); }
    static int pairD0_6() { return (((((eqD(0.0, Double.NaN)) * 3 + neD(0.0, Double.NaN)) * 3 + ltD(0.0, Double.NaN)) * 3 + leD(0.0, Double.NaN)) * 3 + gtD(0.0, Double.NaN)) * 3 + geD(0.0, Double.NaN); }
    static int pairD0_7() { return (((((eqD(0.0, 0x1.0p-1074)) * 3 + neD(0.0, 0x1.0p-1074)) * 3 + ltD(0.0, 0x1.0p-1074)) * 3 + leD(0.0, 0x1.0p-1074)) * 3 + gtD(0.0, 0x1.0p-1074)) * 3 + geD(0.0, 0x1.0p-1074); }
    static int pairD0_8() { return (((((eqD(0.0, -0x1.0p-1074)) * 3 + neD(0.0, -0x1.0p-1074)) * 3 + ltD(0.0, -0x1.0p-1074)) * 3 + leD(0.0, -0x1.0p-1074)) * 3 + gtD(0.0, -0x1.0p-1074)) * 3 + geD(0.0, -0x1.0p-1074); }
    static int pairD1_0() { return (((((eqD(-0.0, 0.0)) * 3 + neD(-0.0, 0.0)) * 3 + ltD(-0.0, 0.0)) * 3 + leD(-0.0, 0.0)) * 3 + gtD(-0.0, 0.0)) * 3 + geD(-0.0, 0.0); }
    static int pairD1_1() { return (((((eqD(-0.0, -0.0)) * 3 + neD(-0.0, -0.0)) * 3 + ltD(-0.0, -0.0)) * 3 + leD(-0.0, -0.0)) * 3 + gtD(-0.0, -0.0)) * 3 + geD(-0.0, -0.0); }
    static int pairD1_2() { return (((((eqD(-0.0, 1.0)) * 3 + neD(-0.0, 1.0)) * 3 + ltD(-0.0, 1.0)) * 3 + leD(-0.0, 1.0)) * 3 + gtD(-0.0, 1.0)) * 3 + geD(-0.0, 1.0); }
    static int pairD1_3() { return (((((eqD(-0.0, -1.0)) * 3 + neD(-0.0, -1.0)) * 3 + ltD(-0.0, -1.0)) * 3 + leD(-0.0, -1.0)) * 3 + gtD(-0.0, -1.0)) * 3 + geD(-0.0, -1.0); }
    static int pairD1_4() { return (((((eqD(-0.0, Double.POSITIVE_INFINITY)) * 3 + neD(-0.0, Double.POSITIVE_INFINITY)) * 3 + ltD(-0.0, Double.POSITIVE_INFINITY)) * 3 + leD(-0.0, Double.POSITIVE_INFINITY)) * 3 + gtD(-0.0, Double.POSITIVE_INFINITY)) * 3 + geD(-0.0, Double.POSITIVE_INFINITY); }
    static int pairD1_5() { return (((((eqD(-0.0, Double.NEGATIVE_INFINITY)) * 3 + neD(-0.0, Double.NEGATIVE_INFINITY)) * 3 + ltD(-0.0, Double.NEGATIVE_INFINITY)) * 3 + leD(-0.0, Double.NEGATIVE_INFINITY)) * 3 + gtD(-0.0, Double.NEGATIVE_INFINITY)) * 3 + geD(-0.0, Double.NEGATIVE_INFINITY); }
    static int pairD1_6() { return (((((eqD(-0.0, Double.NaN)) * 3 + neD(-0.0, Double.NaN)) * 3 + ltD(-0.0, Double.NaN)) * 3 + leD(-0.0, Double.NaN)) * 3 + gtD(-0.0, Double.NaN)) * 3 + geD(-0.0, Double.NaN); }
    static int pairD1_7() { return (((((eqD(-0.0, 0x1.0p-1074)) * 3 + neD(-0.0, 0x1.0p-1074)) * 3 + ltD(-0.0, 0x1.0p-1074)) * 3 + leD(-0.0, 0x1.0p-1074)) * 3 + gtD(-0.0, 0x1.0p-1074)) * 3 + geD(-0.0, 0x1.0p-1074); }
    static int pairD1_8() { return (((((eqD(-0.0, -0x1.0p-1074)) * 3 + neD(-0.0, -0x1.0p-1074)) * 3 + ltD(-0.0, -0x1.0p-1074)) * 3 + leD(-0.0, -0x1.0p-1074)) * 3 + gtD(-0.0, -0x1.0p-1074)) * 3 + geD(-0.0, -0x1.0p-1074); }
    static int pairD2_0() { return (((((eqD(1.0, 0.0)) * 3 + neD(1.0, 0.0)) * 3 + ltD(1.0, 0.0)) * 3 + leD(1.0, 0.0)) * 3 + gtD(1.0, 0.0)) * 3 + geD(1.0, 0.0); }
    static int pairD2_1() { return (((((eqD(1.0, -0.0)) * 3 + neD(1.0, -0.0)) * 3 + ltD(1.0, -0.0)) * 3 + leD(1.0, -0.0)) * 3 + gtD(1.0, -0.0)) * 3 + geD(1.0, -0.0); }
    static int pairD2_2() { return (((((eqD(1.0, 1.0)) * 3 + neD(1.0, 1.0)) * 3 + ltD(1.0, 1.0)) * 3 + leD(1.0, 1.0)) * 3 + gtD(1.0, 1.0)) * 3 + geD(1.0, 1.0); }
    static int pairD2_3() { return (((((eqD(1.0, -1.0)) * 3 + neD(1.0, -1.0)) * 3 + ltD(1.0, -1.0)) * 3 + leD(1.0, -1.0)) * 3 + gtD(1.0, -1.0)) * 3 + geD(1.0, -1.0); }
    static int pairD2_4() { return (((((eqD(1.0, Double.POSITIVE_INFINITY)) * 3 + neD(1.0, Double.POSITIVE_INFINITY)) * 3 + ltD(1.0, Double.POSITIVE_INFINITY)) * 3 + leD(1.0, Double.POSITIVE_INFINITY)) * 3 + gtD(1.0, Double.POSITIVE_INFINITY)) * 3 + geD(1.0, Double.POSITIVE_INFINITY); }
    static int pairD2_5() { return (((((eqD(1.0, Double.NEGATIVE_INFINITY)) * 3 + neD(1.0, Double.NEGATIVE_INFINITY)) * 3 + ltD(1.0, Double.NEGATIVE_INFINITY)) * 3 + leD(1.0, Double.NEGATIVE_INFINITY)) * 3 + gtD(1.0, Double.NEGATIVE_INFINITY)) * 3 + geD(1.0, Double.NEGATIVE_INFINITY); }
    static int pairD2_6() { return (((((eqD(1.0, Double.NaN)) * 3 + neD(1.0, Double.NaN)) * 3 + ltD(1.0, Double.NaN)) * 3 + leD(1.0, Double.NaN)) * 3 + gtD(1.0, Double.NaN)) * 3 + geD(1.0, Double.NaN); }
    static int pairD2_7() { return (((((eqD(1.0, 0x1.0p-1074)) * 3 + neD(1.0, 0x1.0p-1074)) * 3 + ltD(1.0, 0x1.0p-1074)) * 3 + leD(1.0, 0x1.0p-1074)) * 3 + gtD(1.0, 0x1.0p-1074)) * 3 + geD(1.0, 0x1.0p-1074); }
    static int pairD2_8() { return (((((eqD(1.0, -0x1.0p-1074)) * 3 + neD(1.0, -0x1.0p-1074)) * 3 + ltD(1.0, -0x1.0p-1074)) * 3 + leD(1.0, -0x1.0p-1074)) * 3 + gtD(1.0, -0x1.0p-1074)) * 3 + geD(1.0, -0x1.0p-1074); }
    static int pairD3_0() { return (((((eqD(-1.0, 0.0)) * 3 + neD(-1.0, 0.0)) * 3 + ltD(-1.0, 0.0)) * 3 + leD(-1.0, 0.0)) * 3 + gtD(-1.0, 0.0)) * 3 + geD(-1.0, 0.0); }
    static int pairD3_1() { return (((((eqD(-1.0, -0.0)) * 3 + neD(-1.0, -0.0)) * 3 + ltD(-1.0, -0.0)) * 3 + leD(-1.0, -0.0)) * 3 + gtD(-1.0, -0.0)) * 3 + geD(-1.0, -0.0); }
    static int pairD3_2() { return (((((eqD(-1.0, 1.0)) * 3 + neD(-1.0, 1.0)) * 3 + ltD(-1.0, 1.0)) * 3 + leD(-1.0, 1.0)) * 3 + gtD(-1.0, 1.0)) * 3 + geD(-1.0, 1.0); }
    static int pairD3_3() { return (((((eqD(-1.0, -1.0)) * 3 + neD(-1.0, -1.0)) * 3 + ltD(-1.0, -1.0)) * 3 + leD(-1.0, -1.0)) * 3 + gtD(-1.0, -1.0)) * 3 + geD(-1.0, -1.0); }
    static int pairD3_4() { return (((((eqD(-1.0, Double.POSITIVE_INFINITY)) * 3 + neD(-1.0, Double.POSITIVE_INFINITY)) * 3 + ltD(-1.0, Double.POSITIVE_INFINITY)) * 3 + leD(-1.0, Double.POSITIVE_INFINITY)) * 3 + gtD(-1.0, Double.POSITIVE_INFINITY)) * 3 + geD(-1.0, Double.POSITIVE_INFINITY); }
    static int pairD3_5() { return (((((eqD(-1.0, Double.NEGATIVE_INFINITY)) * 3 + neD(-1.0, Double.NEGATIVE_INFINITY)) * 3 + ltD(-1.0, Double.NEGATIVE_INFINITY)) * 3 + leD(-1.0, Double.NEGATIVE_INFINITY)) * 3 + gtD(-1.0, Double.NEGATIVE_INFINITY)) * 3 + geD(-1.0, Double.NEGATIVE_INFINITY); }
    static int pairD3_6() { return (((((eqD(-1.0, Double.NaN)) * 3 + neD(-1.0, Double.NaN)) * 3 + ltD(-1.0, Double.NaN)) * 3 + leD(-1.0, Double.NaN)) * 3 + gtD(-1.0, Double.NaN)) * 3 + geD(-1.0, Double.NaN); }
    static int pairD3_7() { return (((((eqD(-1.0, 0x1.0p-1074)) * 3 + neD(-1.0, 0x1.0p-1074)) * 3 + ltD(-1.0, 0x1.0p-1074)) * 3 + leD(-1.0, 0x1.0p-1074)) * 3 + gtD(-1.0, 0x1.0p-1074)) * 3 + geD(-1.0, 0x1.0p-1074); }
    static int pairD3_8() { return (((((eqD(-1.0, -0x1.0p-1074)) * 3 + neD(-1.0, -0x1.0p-1074)) * 3 + ltD(-1.0, -0x1.0p-1074)) * 3 + leD(-1.0, -0x1.0p-1074)) * 3 + gtD(-1.0, -0x1.0p-1074)) * 3 + geD(-1.0, -0x1.0p-1074); }
    static int pairD4_0() { return (((((eqD(Double.POSITIVE_INFINITY, 0.0)) * 3 + neD(Double.POSITIVE_INFINITY, 0.0)) * 3 + ltD(Double.POSITIVE_INFINITY, 0.0)) * 3 + leD(Double.POSITIVE_INFINITY, 0.0)) * 3 + gtD(Double.POSITIVE_INFINITY, 0.0)) * 3 + geD(Double.POSITIVE_INFINITY, 0.0); }
    static int pairD4_1() { return (((((eqD(Double.POSITIVE_INFINITY, -0.0)) * 3 + neD(Double.POSITIVE_INFINITY, -0.0)) * 3 + ltD(Double.POSITIVE_INFINITY, -0.0)) * 3 + leD(Double.POSITIVE_INFINITY, -0.0)) * 3 + gtD(Double.POSITIVE_INFINITY, -0.0)) * 3 + geD(Double.POSITIVE_INFINITY, -0.0); }
    static int pairD4_2() { return (((((eqD(Double.POSITIVE_INFINITY, 1.0)) * 3 + neD(Double.POSITIVE_INFINITY, 1.0)) * 3 + ltD(Double.POSITIVE_INFINITY, 1.0)) * 3 + leD(Double.POSITIVE_INFINITY, 1.0)) * 3 + gtD(Double.POSITIVE_INFINITY, 1.0)) * 3 + geD(Double.POSITIVE_INFINITY, 1.0); }
    static int pairD4_3() { return (((((eqD(Double.POSITIVE_INFINITY, -1.0)) * 3 + neD(Double.POSITIVE_INFINITY, -1.0)) * 3 + ltD(Double.POSITIVE_INFINITY, -1.0)) * 3 + leD(Double.POSITIVE_INFINITY, -1.0)) * 3 + gtD(Double.POSITIVE_INFINITY, -1.0)) * 3 + geD(Double.POSITIVE_INFINITY, -1.0); }
    static int pairD4_4() { return (((((eqD(Double.POSITIVE_INFINITY, Double.POSITIVE_INFINITY)) * 3 + neD(Double.POSITIVE_INFINITY, Double.POSITIVE_INFINITY)) * 3 + ltD(Double.POSITIVE_INFINITY, Double.POSITIVE_INFINITY)) * 3 + leD(Double.POSITIVE_INFINITY, Double.POSITIVE_INFINITY)) * 3 + gtD(Double.POSITIVE_INFINITY, Double.POSITIVE_INFINITY)) * 3 + geD(Double.POSITIVE_INFINITY, Double.POSITIVE_INFINITY); }
    static int pairD4_5() { return (((((eqD(Double.POSITIVE_INFINITY, Double.NEGATIVE_INFINITY)) * 3 + neD(Double.POSITIVE_INFINITY, Double.NEGATIVE_INFINITY)) * 3 + ltD(Double.POSITIVE_INFINITY, Double.NEGATIVE_INFINITY)) * 3 + leD(Double.POSITIVE_INFINITY, Double.NEGATIVE_INFINITY)) * 3 + gtD(Double.POSITIVE_INFINITY, Double.NEGATIVE_INFINITY)) * 3 + geD(Double.POSITIVE_INFINITY, Double.NEGATIVE_INFINITY); }
    static int pairD4_6() { return (((((eqD(Double.POSITIVE_INFINITY, Double.NaN)) * 3 + neD(Double.POSITIVE_INFINITY, Double.NaN)) * 3 + ltD(Double.POSITIVE_INFINITY, Double.NaN)) * 3 + leD(Double.POSITIVE_INFINITY, Double.NaN)) * 3 + gtD(Double.POSITIVE_INFINITY, Double.NaN)) * 3 + geD(Double.POSITIVE_INFINITY, Double.NaN); }
    static int pairD4_7() { return (((((eqD(Double.POSITIVE_INFINITY, 0x1.0p-1074)) * 3 + neD(Double.POSITIVE_INFINITY, 0x1.0p-1074)) * 3 + ltD(Double.POSITIVE_INFINITY, 0x1.0p-1074)) * 3 + leD(Double.POSITIVE_INFINITY, 0x1.0p-1074)) * 3 + gtD(Double.POSITIVE_INFINITY, 0x1.0p-1074)) * 3 + geD(Double.POSITIVE_INFINITY, 0x1.0p-1074); }
    static int pairD4_8() { return (((((eqD(Double.POSITIVE_INFINITY, -0x1.0p-1074)) * 3 + neD(Double.POSITIVE_INFINITY, -0x1.0p-1074)) * 3 + ltD(Double.POSITIVE_INFINITY, -0x1.0p-1074)) * 3 + leD(Double.POSITIVE_INFINITY, -0x1.0p-1074)) * 3 + gtD(Double.POSITIVE_INFINITY, -0x1.0p-1074)) * 3 + geD(Double.POSITIVE_INFINITY, -0x1.0p-1074); }
    static int pairD5_0() { return (((((eqD(Double.NEGATIVE_INFINITY, 0.0)) * 3 + neD(Double.NEGATIVE_INFINITY, 0.0)) * 3 + ltD(Double.NEGATIVE_INFINITY, 0.0)) * 3 + leD(Double.NEGATIVE_INFINITY, 0.0)) * 3 + gtD(Double.NEGATIVE_INFINITY, 0.0)) * 3 + geD(Double.NEGATIVE_INFINITY, 0.0); }
    static int pairD5_1() { return (((((eqD(Double.NEGATIVE_INFINITY, -0.0)) * 3 + neD(Double.NEGATIVE_INFINITY, -0.0)) * 3 + ltD(Double.NEGATIVE_INFINITY, -0.0)) * 3 + leD(Double.NEGATIVE_INFINITY, -0.0)) * 3 + gtD(Double.NEGATIVE_INFINITY, -0.0)) * 3 + geD(Double.NEGATIVE_INFINITY, -0.0); }
    static int pairD5_2() { return (((((eqD(Double.NEGATIVE_INFINITY, 1.0)) * 3 + neD(Double.NEGATIVE_INFINITY, 1.0)) * 3 + ltD(Double.NEGATIVE_INFINITY, 1.0)) * 3 + leD(Double.NEGATIVE_INFINITY, 1.0)) * 3 + gtD(Double.NEGATIVE_INFINITY, 1.0)) * 3 + geD(Double.NEGATIVE_INFINITY, 1.0); }
    static int pairD5_3() { return (((((eqD(Double.NEGATIVE_INFINITY, -1.0)) * 3 + neD(Double.NEGATIVE_INFINITY, -1.0)) * 3 + ltD(Double.NEGATIVE_INFINITY, -1.0)) * 3 + leD(Double.NEGATIVE_INFINITY, -1.0)) * 3 + gtD(Double.NEGATIVE_INFINITY, -1.0)) * 3 + geD(Double.NEGATIVE_INFINITY, -1.0); }
    static int pairD5_4() { return (((((eqD(Double.NEGATIVE_INFINITY, Double.POSITIVE_INFINITY)) * 3 + neD(Double.NEGATIVE_INFINITY, Double.POSITIVE_INFINITY)) * 3 + ltD(Double.NEGATIVE_INFINITY, Double.POSITIVE_INFINITY)) * 3 + leD(Double.NEGATIVE_INFINITY, Double.POSITIVE_INFINITY)) * 3 + gtD(Double.NEGATIVE_INFINITY, Double.POSITIVE_INFINITY)) * 3 + geD(Double.NEGATIVE_INFINITY, Double.POSITIVE_INFINITY); }
    static int pairD5_5() { return (((((eqD(Double.NEGATIVE_INFINITY, Double.NEGATIVE_INFINITY)) * 3 + neD(Double.NEGATIVE_INFINITY, Double.NEGATIVE_INFINITY)) * 3 + ltD(Double.NEGATIVE_INFINITY, Double.NEGATIVE_INFINITY)) * 3 + leD(Double.NEGATIVE_INFINITY, Double.NEGATIVE_INFINITY)) * 3 + gtD(Double.NEGATIVE_INFINITY, Double.NEGATIVE_INFINITY)) * 3 + geD(Double.NEGATIVE_INFINITY, Double.NEGATIVE_INFINITY); }
    static int pairD5_6() { return (((((eqD(Double.NEGATIVE_INFINITY, Double.NaN)) * 3 + neD(Double.NEGATIVE_INFINITY, Double.NaN)) * 3 + ltD(Double.NEGATIVE_INFINITY, Double.NaN)) * 3 + leD(Double.NEGATIVE_INFINITY, Double.NaN)) * 3 + gtD(Double.NEGATIVE_INFINITY, Double.NaN)) * 3 + geD(Double.NEGATIVE_INFINITY, Double.NaN); }
    static int pairD5_7() { return (((((eqD(Double.NEGATIVE_INFINITY, 0x1.0p-1074)) * 3 + neD(Double.NEGATIVE_INFINITY, 0x1.0p-1074)) * 3 + ltD(Double.NEGATIVE_INFINITY, 0x1.0p-1074)) * 3 + leD(Double.NEGATIVE_INFINITY, 0x1.0p-1074)) * 3 + gtD(Double.NEGATIVE_INFINITY, 0x1.0p-1074)) * 3 + geD(Double.NEGATIVE_INFINITY, 0x1.0p-1074); }
    static int pairD5_8() { return (((((eqD(Double.NEGATIVE_INFINITY, -0x1.0p-1074)) * 3 + neD(Double.NEGATIVE_INFINITY, -0x1.0p-1074)) * 3 + ltD(Double.NEGATIVE_INFINITY, -0x1.0p-1074)) * 3 + leD(Double.NEGATIVE_INFINITY, -0x1.0p-1074)) * 3 + gtD(Double.NEGATIVE_INFINITY, -0x1.0p-1074)) * 3 + geD(Double.NEGATIVE_INFINITY, -0x1.0p-1074); }
    static int pairD6_0() { return (((((eqD(Double.NaN, 0.0)) * 3 + neD(Double.NaN, 0.0)) * 3 + ltD(Double.NaN, 0.0)) * 3 + leD(Double.NaN, 0.0)) * 3 + gtD(Double.NaN, 0.0)) * 3 + geD(Double.NaN, 0.0); }
    static int pairD6_1() { return (((((eqD(Double.NaN, -0.0)) * 3 + neD(Double.NaN, -0.0)) * 3 + ltD(Double.NaN, -0.0)) * 3 + leD(Double.NaN, -0.0)) * 3 + gtD(Double.NaN, -0.0)) * 3 + geD(Double.NaN, -0.0); }
    static int pairD6_2() { return (((((eqD(Double.NaN, 1.0)) * 3 + neD(Double.NaN, 1.0)) * 3 + ltD(Double.NaN, 1.0)) * 3 + leD(Double.NaN, 1.0)) * 3 + gtD(Double.NaN, 1.0)) * 3 + geD(Double.NaN, 1.0); }
    static int pairD6_3() { return (((((eqD(Double.NaN, -1.0)) * 3 + neD(Double.NaN, -1.0)) * 3 + ltD(Double.NaN, -1.0)) * 3 + leD(Double.NaN, -1.0)) * 3 + gtD(Double.NaN, -1.0)) * 3 + geD(Double.NaN, -1.0); }
    static int pairD6_4() { return (((((eqD(Double.NaN, Double.POSITIVE_INFINITY)) * 3 + neD(Double.NaN, Double.POSITIVE_INFINITY)) * 3 + ltD(Double.NaN, Double.POSITIVE_INFINITY)) * 3 + leD(Double.NaN, Double.POSITIVE_INFINITY)) * 3 + gtD(Double.NaN, Double.POSITIVE_INFINITY)) * 3 + geD(Double.NaN, Double.POSITIVE_INFINITY); }
    static int pairD6_5() { return (((((eqD(Double.NaN, Double.NEGATIVE_INFINITY)) * 3 + neD(Double.NaN, Double.NEGATIVE_INFINITY)) * 3 + ltD(Double.NaN, Double.NEGATIVE_INFINITY)) * 3 + leD(Double.NaN, Double.NEGATIVE_INFINITY)) * 3 + gtD(Double.NaN, Double.NEGATIVE_INFINITY)) * 3 + geD(Double.NaN, Double.NEGATIVE_INFINITY); }
    static int pairD6_6() { return (((((eqD(Double.NaN, Double.NaN)) * 3 + neD(Double.NaN, Double.NaN)) * 3 + ltD(Double.NaN, Double.NaN)) * 3 + leD(Double.NaN, Double.NaN)) * 3 + gtD(Double.NaN, Double.NaN)) * 3 + geD(Double.NaN, Double.NaN); }
    static int pairD6_7() { return (((((eqD(Double.NaN, 0x1.0p-1074)) * 3 + neD(Double.NaN, 0x1.0p-1074)) * 3 + ltD(Double.NaN, 0x1.0p-1074)) * 3 + leD(Double.NaN, 0x1.0p-1074)) * 3 + gtD(Double.NaN, 0x1.0p-1074)) * 3 + geD(Double.NaN, 0x1.0p-1074); }
    static int pairD6_8() { return (((((eqD(Double.NaN, -0x1.0p-1074)) * 3 + neD(Double.NaN, -0x1.0p-1074)) * 3 + ltD(Double.NaN, -0x1.0p-1074)) * 3 + leD(Double.NaN, -0x1.0p-1074)) * 3 + gtD(Double.NaN, -0x1.0p-1074)) * 3 + geD(Double.NaN, -0x1.0p-1074); }
    static int pairD7_0() { return (((((eqD(0x1.0p-1074, 0.0)) * 3 + neD(0x1.0p-1074, 0.0)) * 3 + ltD(0x1.0p-1074, 0.0)) * 3 + leD(0x1.0p-1074, 0.0)) * 3 + gtD(0x1.0p-1074, 0.0)) * 3 + geD(0x1.0p-1074, 0.0); }
    static int pairD7_1() { return (((((eqD(0x1.0p-1074, -0.0)) * 3 + neD(0x1.0p-1074, -0.0)) * 3 + ltD(0x1.0p-1074, -0.0)) * 3 + leD(0x1.0p-1074, -0.0)) * 3 + gtD(0x1.0p-1074, -0.0)) * 3 + geD(0x1.0p-1074, -0.0); }
    static int pairD7_2() { return (((((eqD(0x1.0p-1074, 1.0)) * 3 + neD(0x1.0p-1074, 1.0)) * 3 + ltD(0x1.0p-1074, 1.0)) * 3 + leD(0x1.0p-1074, 1.0)) * 3 + gtD(0x1.0p-1074, 1.0)) * 3 + geD(0x1.0p-1074, 1.0); }
    static int pairD7_3() { return (((((eqD(0x1.0p-1074, -1.0)) * 3 + neD(0x1.0p-1074, -1.0)) * 3 + ltD(0x1.0p-1074, -1.0)) * 3 + leD(0x1.0p-1074, -1.0)) * 3 + gtD(0x1.0p-1074, -1.0)) * 3 + geD(0x1.0p-1074, -1.0); }
    static int pairD7_4() { return (((((eqD(0x1.0p-1074, Double.POSITIVE_INFINITY)) * 3 + neD(0x1.0p-1074, Double.POSITIVE_INFINITY)) * 3 + ltD(0x1.0p-1074, Double.POSITIVE_INFINITY)) * 3 + leD(0x1.0p-1074, Double.POSITIVE_INFINITY)) * 3 + gtD(0x1.0p-1074, Double.POSITIVE_INFINITY)) * 3 + geD(0x1.0p-1074, Double.POSITIVE_INFINITY); }
    static int pairD7_5() { return (((((eqD(0x1.0p-1074, Double.NEGATIVE_INFINITY)) * 3 + neD(0x1.0p-1074, Double.NEGATIVE_INFINITY)) * 3 + ltD(0x1.0p-1074, Double.NEGATIVE_INFINITY)) * 3 + leD(0x1.0p-1074, Double.NEGATIVE_INFINITY)) * 3 + gtD(0x1.0p-1074, Double.NEGATIVE_INFINITY)) * 3 + geD(0x1.0p-1074, Double.NEGATIVE_INFINITY); }
    static int pairD7_6() { return (((((eqD(0x1.0p-1074, Double.NaN)) * 3 + neD(0x1.0p-1074, Double.NaN)) * 3 + ltD(0x1.0p-1074, Double.NaN)) * 3 + leD(0x1.0p-1074, Double.NaN)) * 3 + gtD(0x1.0p-1074, Double.NaN)) * 3 + geD(0x1.0p-1074, Double.NaN); }
    static int pairD7_7() { return (((((eqD(0x1.0p-1074, 0x1.0p-1074)) * 3 + neD(0x1.0p-1074, 0x1.0p-1074)) * 3 + ltD(0x1.0p-1074, 0x1.0p-1074)) * 3 + leD(0x1.0p-1074, 0x1.0p-1074)) * 3 + gtD(0x1.0p-1074, 0x1.0p-1074)) * 3 + geD(0x1.0p-1074, 0x1.0p-1074); }
    static int pairD7_8() { return (((((eqD(0x1.0p-1074, -0x1.0p-1074)) * 3 + neD(0x1.0p-1074, -0x1.0p-1074)) * 3 + ltD(0x1.0p-1074, -0x1.0p-1074)) * 3 + leD(0x1.0p-1074, -0x1.0p-1074)) * 3 + gtD(0x1.0p-1074, -0x1.0p-1074)) * 3 + geD(0x1.0p-1074, -0x1.0p-1074); }
    static int pairD8_0() { return (((((eqD(-0x1.0p-1074, 0.0)) * 3 + neD(-0x1.0p-1074, 0.0)) * 3 + ltD(-0x1.0p-1074, 0.0)) * 3 + leD(-0x1.0p-1074, 0.0)) * 3 + gtD(-0x1.0p-1074, 0.0)) * 3 + geD(-0x1.0p-1074, 0.0); }
    static int pairD8_1() { return (((((eqD(-0x1.0p-1074, -0.0)) * 3 + neD(-0x1.0p-1074, -0.0)) * 3 + ltD(-0x1.0p-1074, -0.0)) * 3 + leD(-0x1.0p-1074, -0.0)) * 3 + gtD(-0x1.0p-1074, -0.0)) * 3 + geD(-0x1.0p-1074, -0.0); }
    static int pairD8_2() { return (((((eqD(-0x1.0p-1074, 1.0)) * 3 + neD(-0x1.0p-1074, 1.0)) * 3 + ltD(-0x1.0p-1074, 1.0)) * 3 + leD(-0x1.0p-1074, 1.0)) * 3 + gtD(-0x1.0p-1074, 1.0)) * 3 + geD(-0x1.0p-1074, 1.0); }
    static int pairD8_3() { return (((((eqD(-0x1.0p-1074, -1.0)) * 3 + neD(-0x1.0p-1074, -1.0)) * 3 + ltD(-0x1.0p-1074, -1.0)) * 3 + leD(-0x1.0p-1074, -1.0)) * 3 + gtD(-0x1.0p-1074, -1.0)) * 3 + geD(-0x1.0p-1074, -1.0); }
    static int pairD8_4() { return (((((eqD(-0x1.0p-1074, Double.POSITIVE_INFINITY)) * 3 + neD(-0x1.0p-1074, Double.POSITIVE_INFINITY)) * 3 + ltD(-0x1.0p-1074, Double.POSITIVE_INFINITY)) * 3 + leD(-0x1.0p-1074, Double.POSITIVE_INFINITY)) * 3 + gtD(-0x1.0p-1074, Double.POSITIVE_INFINITY)) * 3 + geD(-0x1.0p-1074, Double.POSITIVE_INFINITY); }
    static int pairD8_5() { return (((((eqD(-0x1.0p-1074, Double.NEGATIVE_INFINITY)) * 3 + neD(-0x1.0p-1074, Double.NEGATIVE_INFINITY)) * 3 + ltD(-0x1.0p-1074, Double.NEGATIVE_INFINITY)) * 3 + leD(-0x1.0p-1074, Double.NEGATIVE_INFINITY)) * 3 + gtD(-0x1.0p-1074, Double.NEGATIVE_INFINITY)) * 3 + geD(-0x1.0p-1074, Double.NEGATIVE_INFINITY); }
    static int pairD8_6() { return (((((eqD(-0x1.0p-1074, Double.NaN)) * 3 + neD(-0x1.0p-1074, Double.NaN)) * 3 + ltD(-0x1.0p-1074, Double.NaN)) * 3 + leD(-0x1.0p-1074, Double.NaN)) * 3 + gtD(-0x1.0p-1074, Double.NaN)) * 3 + geD(-0x1.0p-1074, Double.NaN); }
    static int pairD8_7() { return (((((eqD(-0x1.0p-1074, 0x1.0p-1074)) * 3 + neD(-0x1.0p-1074, 0x1.0p-1074)) * 3 + ltD(-0x1.0p-1074, 0x1.0p-1074)) * 3 + leD(-0x1.0p-1074, 0x1.0p-1074)) * 3 + gtD(-0x1.0p-1074, 0x1.0p-1074)) * 3 + geD(-0x1.0p-1074, 0x1.0p-1074); }
    static int pairD8_8() { return (((((eqD(-0x1.0p-1074, -0x1.0p-1074)) * 3 + neD(-0x1.0p-1074, -0x1.0p-1074)) * 3 + ltD(-0x1.0p-1074, -0x1.0p-1074)) * 3 + leD(-0x1.0p-1074, -0x1.0p-1074)) * 3 + gtD(-0x1.0p-1074, -0x1.0p-1074)) * 3 + geD(-0x1.0p-1074, -0x1.0p-1074); }
    static int finished;
    static void clamp(float value, int kind) {
        try {
            float result = switch (kind) {
                case 0 -> Math.clamp(value, 0.0f, 1.0f);
                case 1 -> Math.clamp(value, -0.0f, 0.0f);
                case 2 -> Math.clamp(value, 0.0f, -0.0f);
                case 3 -> Math.clamp(value, Float.NaN, 1.0f);
                case 4 -> Math.clamp(value, 0.0f, Float.NaN);
                case 5 -> Math.clamp(value, 2.0f, 1.0f);
                default -> Math.clamp(value, Float.NEGATIVE_INFINITY, Float.POSITIVE_INFINITY);
            };
            System.out.println(Float.floatToIntBits(result));
        } catch (IllegalArgumentException e) {
            System.out.println(e.getClass().getName());
        } finally {
            finished++;
        }
    }
    static void clamp(double value, int kind) {
        try {
            double result = switch (kind) {
                case 0 -> Math.clamp(value, 0.0, 1.0);
                case 1 -> Math.clamp(value, -0.0, 0.0);
                case 2 -> Math.clamp(value, 0.0, -0.0);
                case 3 -> Math.clamp(value, Double.NaN, 1.0);
                case 4 -> Math.clamp(value, 0.0, Double.NaN);
                case 5 -> Math.clamp(value, 2.0, 1.0);
                default -> Math.clamp(value, Double.NEGATIVE_INFINITY, Double.POSITIVE_INFINITY);
            };
            System.out.println(Double.doubleToLongBits(result));
        } catch (IllegalArgumentException e) {
            System.out.println(e.getClass().getName());
        } finally {
            finished++;
        }
    }
    public static void main(String[] args) {
        System.out.println(pairF0_0());
        System.out.println(pairF0_1());
        System.out.println(pairF0_2());
        System.out.println(pairF0_3());
        System.out.println(pairF0_4());
        System.out.println(pairF0_5());
        System.out.println(pairF0_6());
        System.out.println(pairF0_7());
        System.out.println(pairF0_8());
        System.out.println(pairF1_0());
        System.out.println(pairF1_1());
        System.out.println(pairF1_2());
        System.out.println(pairF1_3());
        System.out.println(pairF1_4());
        System.out.println(pairF1_5());
        System.out.println(pairF1_6());
        System.out.println(pairF1_7());
        System.out.println(pairF1_8());
        System.out.println(pairF2_0());
        System.out.println(pairF2_1());
        System.out.println(pairF2_2());
        System.out.println(pairF2_3());
        System.out.println(pairF2_4());
        System.out.println(pairF2_5());
        System.out.println(pairF2_6());
        System.out.println(pairF2_7());
        System.out.println(pairF2_8());
        System.out.println(pairF3_0());
        System.out.println(pairF3_1());
        System.out.println(pairF3_2());
        System.out.println(pairF3_3());
        System.out.println(pairF3_4());
        System.out.println(pairF3_5());
        System.out.println(pairF3_6());
        System.out.println(pairF3_7());
        System.out.println(pairF3_8());
        System.out.println(pairF4_0());
        System.out.println(pairF4_1());
        System.out.println(pairF4_2());
        System.out.println(pairF4_3());
        System.out.println(pairF4_4());
        System.out.println(pairF4_5());
        System.out.println(pairF4_6());
        System.out.println(pairF4_7());
        System.out.println(pairF4_8());
        System.out.println(pairF5_0());
        System.out.println(pairF5_1());
        System.out.println(pairF5_2());
        System.out.println(pairF5_3());
        System.out.println(pairF5_4());
        System.out.println(pairF5_5());
        System.out.println(pairF5_6());
        System.out.println(pairF5_7());
        System.out.println(pairF5_8());
        System.out.println(pairF6_0());
        System.out.println(pairF6_1());
        System.out.println(pairF6_2());
        System.out.println(pairF6_3());
        System.out.println(pairF6_4());
        System.out.println(pairF6_5());
        System.out.println(pairF6_6());
        System.out.println(pairF6_7());
        System.out.println(pairF6_8());
        System.out.println(pairF7_0());
        System.out.println(pairF7_1());
        System.out.println(pairF7_2());
        System.out.println(pairF7_3());
        System.out.println(pairF7_4());
        System.out.println(pairF7_5());
        System.out.println(pairF7_6());
        System.out.println(pairF7_7());
        System.out.println(pairF7_8());
        System.out.println(pairF8_0());
        System.out.println(pairF8_1());
        System.out.println(pairF8_2());
        System.out.println(pairF8_3());
        System.out.println(pairF8_4());
        System.out.println(pairF8_5());
        System.out.println(pairF8_6());
        System.out.println(pairF8_7());
        System.out.println(pairF8_8());
        System.out.println(pairD0_0());
        System.out.println(pairD0_1());
        System.out.println(pairD0_2());
        System.out.println(pairD0_3());
        System.out.println(pairD0_4());
        System.out.println(pairD0_5());
        System.out.println(pairD0_6());
        System.out.println(pairD0_7());
        System.out.println(pairD0_8());
        System.out.println(pairD1_0());
        System.out.println(pairD1_1());
        System.out.println(pairD1_2());
        System.out.println(pairD1_3());
        System.out.println(pairD1_4());
        System.out.println(pairD1_5());
        System.out.println(pairD1_6());
        System.out.println(pairD1_7());
        System.out.println(pairD1_8());
        System.out.println(pairD2_0());
        System.out.println(pairD2_1());
        System.out.println(pairD2_2());
        System.out.println(pairD2_3());
        System.out.println(pairD2_4());
        System.out.println(pairD2_5());
        System.out.println(pairD2_6());
        System.out.println(pairD2_7());
        System.out.println(pairD2_8());
        System.out.println(pairD3_0());
        System.out.println(pairD3_1());
        System.out.println(pairD3_2());
        System.out.println(pairD3_3());
        System.out.println(pairD3_4());
        System.out.println(pairD3_5());
        System.out.println(pairD3_6());
        System.out.println(pairD3_7());
        System.out.println(pairD3_8());
        System.out.println(pairD4_0());
        System.out.println(pairD4_1());
        System.out.println(pairD4_2());
        System.out.println(pairD4_3());
        System.out.println(pairD4_4());
        System.out.println(pairD4_5());
        System.out.println(pairD4_6());
        System.out.println(pairD4_7());
        System.out.println(pairD4_8());
        System.out.println(pairD5_0());
        System.out.println(pairD5_1());
        System.out.println(pairD5_2());
        System.out.println(pairD5_3());
        System.out.println(pairD5_4());
        System.out.println(pairD5_5());
        System.out.println(pairD5_6());
        System.out.println(pairD5_7());
        System.out.println(pairD5_8());
        System.out.println(pairD6_0());
        System.out.println(pairD6_1());
        System.out.println(pairD6_2());
        System.out.println(pairD6_3());
        System.out.println(pairD6_4());
        System.out.println(pairD6_5());
        System.out.println(pairD6_6());
        System.out.println(pairD6_7());
        System.out.println(pairD6_8());
        System.out.println(pairD7_0());
        System.out.println(pairD7_1());
        System.out.println(pairD7_2());
        System.out.println(pairD7_3());
        System.out.println(pairD7_4());
        System.out.println(pairD7_5());
        System.out.println(pairD7_6());
        System.out.println(pairD7_7());
        System.out.println(pairD7_8());
        System.out.println(pairD8_0());
        System.out.println(pairD8_1());
        System.out.println(pairD8_2());
        System.out.println(pairD8_3());
        System.out.println(pairD8_4());
        System.out.println(pairD8_5());
        System.out.println(pairD8_6());
        System.out.println(pairD8_7());
        System.out.println(pairD8_8());
        float[] floats = {0.0f, -0.0f, 2.0f, -2.0f, Float.NaN, Float.POSITIVE_INFINITY, Float.NEGATIVE_INFINITY};
        for (float f : floats) {
            for (int k = 0; k < 7; k++) {
                clamp(f, k);
                clamp((double) f, k);
            }
        }
        System.out.println(finished);
    }
}
