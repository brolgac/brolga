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
 *  Changed by the brolgac project: renamed from TeaVM's TFileSystem to java.nio.file.FileSystem,
 *  and possibly edited since. classlib/imported.toml records the upstream file and commit.
 */
package java.nio.file;

import java.io.Closeable;
import java.util.Set;
import java.nio.file.spi.FileSystemProvider;

public abstract class FileSystem implements Closeable {
    protected FileSystem() {
    }

    public abstract Path getPath(String first, String... more);

    public abstract boolean isOpen();

    public abstract boolean isReadOnly();

    public abstract String getSeparator();

    public abstract PathMatcher getPathMatcher(String syntaxAndPattern);

    public abstract Iterable<Path> getRootDirectories();

    public abstract Set<String> supportedFileAttributeViews();

    public abstract FileSystemProvider provider();
}
