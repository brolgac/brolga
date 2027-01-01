/*
 *  Copyright 2015 Alexey Andreev.
 *
 *  Licensed under the Apache License, Version 2.0 (the "License");
 *  you may not use this file except in compliance with the License.
 *  You may obtain a copy of the License at
 *
 *       http://www.apache.org/licenses/LICENSE-2.0
 *
 *  Unless required by applicable law or agreed to in writing, software
 *  distributed under the License is distributed on an "AS IS" BASIS,
 *  WITHOUT WARRANTIES OR CONDITIONS OF ANY KIND, either express or implied.
 *  See the License for the specific language governing permissions and
 *  limitations under the License.
 */
/*
 *  Changed by the brolgac project: renamed from TeaVM's TAnnotatedElement to java.lang.reflect.AnnotatedElement,
 *  and possibly edited since. classlib/imported.toml records the upstream file and commit.
 */
package java.lang.reflect;

import java.lang.annotation.Annotation;
import java.util.Objects;

/** The built-in Class implements these through the helpers in Annotations. */
public interface AnnotatedElement {
    default boolean isAnnotationPresent(Class<? extends Annotation> annotationClass) {
        return getAnnotation(annotationClass) != null;
    }

    default <T extends Annotation> T getAnnotation(Class<T> annotationClass) {
        Object receiver = this;
        if (receiver instanceof Class<?> cls) return cls.getAnnotation(annotationClass);
        throw new AbstractMethodError();
    }

    default Annotation[] getAnnotations() {
        Object receiver = this;
        if (receiver instanceof Class<?> cls) return cls.getAnnotations();
        throw new AbstractMethodError();
    }

    default Annotation[] getDeclaredAnnotations() {
        Object receiver = this;
        if (receiver instanceof Class<?> cls) return cls.getDeclaredAnnotations();
        throw new AbstractMethodError();
    }

    default <T extends Annotation> T getDeclaredAnnotation(Class<T> annotationClass) {
        Objects.requireNonNull(annotationClass);
        Object receiver = this;
        if (receiver instanceof Class<?> cls) return cls.getDeclaredAnnotation(annotationClass);
        for (Annotation annot : getDeclaredAnnotations()) {
            if (annot.annotationType() == annotationClass) return annotationClass.cast(annot);
        }
        return null;
    }

    default <T extends Annotation> T[] getAnnotationsByType(Class<T> annotationClass) {
        Object receiver = this;
        if (receiver instanceof Class<?> cls) return cls.getAnnotationsByType(annotationClass);
        return getDeclaredAnnotationsByType(annotationClass);
    }

    default <T extends Annotation> T[] getDeclaredAnnotationsByType(Class<T> annotationClass) {
        Object receiver = this;
        if (receiver instanceof Class<?> cls) return cls.getDeclaredAnnotationsByType(annotationClass);
        return brolga.internal.Annotations.declaredByType(this, annotationClass);
    }
}
