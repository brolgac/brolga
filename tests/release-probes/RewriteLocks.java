import java.io.IOException;
import java.lang.classfile.ClassFile;
import java.lang.constant.ClassDesc;
import java.lang.constant.ConstantDescs;
import java.lang.constant.MethodTypeDesc;
import java.nio.file.Files;
import java.nio.file.Path;

/** Writes a class {@code Locks} that the verifier accepts and {@code javac} never writes. */
public class RewriteLocks {
    public static void main(String[] args) throws IOException {
        var type = MethodTypeDesc.of(ConstantDescs.CD_void, ConstantDescs.CD_Object);
        byte[] bytes = ClassFile.of().build(ClassDesc.of("Locks"), locks -> locks
                .withMethodBody("enterOnly", type, ClassFile.ACC_STATIC,
                        code -> code.aload(0).monitorenter().return_())
                .withMethodBody("exitOnly", type, ClassFile.ACC_STATIC,
                        code -> code.aload(0).monitorexit().return_()));
        Files.write(Path.of(args[0]), bytes);
    }
}
