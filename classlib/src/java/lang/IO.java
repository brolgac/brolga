/*
 *  Copyright 2025 ihromant.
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
 *  Changed by the brolgac project: renamed from TeaVM's TIO to java.lang.IO,
 *  and possibly edited since. classlib/imported.toml records the upstream file and commit.
 */
package java.lang;

import java.io.BufferedReader;
import java.io.IOError;
import java.io.IOException;
import java.io.InputStreamReader;
import java.nio.charset.Charset;
import java.nio.charset.StandardCharsets;

public final class IO {
    /**
     * Reads standard input for {@link #readln()}. The first call binds it to the stream and the
     * charset in force then, so a later {@code System.setIn} does not affect it.
     */
    private static BufferedReader input;

    private IO() {
        throw new Error();
    }

    public static void println(Object obj) {
        System.out.println(obj);
    }

    public static void println() {
        System.out.println();
    }

    public static void print(Object obj) {
        System.out.print(obj);
    }

    public static String readln() {
        if (input == null) {
            // Making the reader can wait for a class initialization and so switch threads.
            BufferedReader reader = new BufferedReader(new InputStreamReader(System.in, inputCharset()));
            if (input == null) {
                input = reader;
            }
        }
        try {
            return input.readLine();
        } catch (IOException e) {
            throw new IOError(e);
        }
    }

    public static String readln(String prompt) {
        print(prompt);
        return readln();
    }

    /** The charset {@code stdin.encoding} names, or UTF-8 when it names none a property can select. */
    private static Charset inputCharset() {
        Charset named = Charset.__jrtPropertyCharset(System.getProperty("stdin.encoding"));
        return named != null ? named : StandardCharsets.UTF_8;
    }
}
