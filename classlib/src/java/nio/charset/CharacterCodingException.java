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
 *  Changed by the brolgac project: renamed from TeaVM's TCharacterCodingException to java.nio.charset.CharacterCodingException,
 *  and possibly edited since. classlib/imported.toml records the upstream file and commit.
 */
package java.nio.charset;

import java.io.IOException;

public class CharacterCodingException extends IOException {
    private static final long serialVersionUID = -2432441010404243409L;

    public CharacterCodingException() {
        super();
    }
}
