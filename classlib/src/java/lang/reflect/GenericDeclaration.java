/*
 *  Copyright 2025 Alexey Andreev.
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
 *  Changed by the brolgac project: renamed from TeaVM's TGenericDeclaration to java.lang.reflect.GenericDeclaration,
 *  and possibly edited since. classlib/imported.toml records the upstream file and commit.
 */
package java.lang.reflect;

/** A marker here: {@code getTypeParameters} reads a generic signature (#718). */
public interface GenericDeclaration extends AnnotatedElement {
}
