// Writing a class file with java.lang.classfile.
import java.lang.classfile.ClassFile;
import java.lang.constant.ClassDesc;

public class ClassFileApi {
    public static void main(String[] args) {
        System.out.println(ClassFile.of().build(ClassDesc.of("A"), b -> {}).length > 0);
    }
}
