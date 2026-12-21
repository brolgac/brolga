# The web page

`just site` builds the project's web page from this folder, `INSTALL.md` and a status page. It publishes nothing.

| File | Contents |
| --- | --- |
| `front.html` | The front page: its text, style and script. `scripts/web_page.py` fills in each `{{NAME}}` |
| `figures.json` | The run times in the two bar charts, and the measurement date, commit and CPU type |
| `programs.json` | One entry for each dot pair in the scatter plots: lines of code, peak memory and build time, with the same provenance |
| `program-selection.json` | The programs `scripts/native_image_compare.py --site-programs` measures for the page |

## Rules for the front page

- A heading names no program and no count. It stays true when a program is added or measured again.
- A number that a measurement can change comes from the two data files.
- A program used as an example is introduced as one of the applications we test with.
- A scatter plot puts lines of code on the x-axis, labels both axes, and says how many programs it shows.

## Figures

- Every program ran in the same hardened container on one machine with `LC_ALL=C.UTF-8`. OpenJDK could use every available CPU for its compiler and collector; brolga and Native Image were placed on CPU 8 for their single-threaded programs. The JSON and YAML drivers use their normal Unicode inputs.
- Peak memory is the median process peak of 30 runs after three warmups. Build time is the median of five builds.
- `scripts/native_image_compare.py --site-data --results DIR` writes both JSON files only from a complete, clean 32-program run with the settings above and the selected programs' pinned arguments. The files carry its commit, date and CPU type; no host name is recorded.
- `lines` counts nonblank, noncomment lines in the Java source files for classes `javac` emitted. Text inside Java text blocks counts as source, including comment-looking text. Libraries compiled from source are included; the JDK and prebuilt jars are excluded.
- The run helper starts a fresh process for each warmup and sample, truncating stdout on every launch. After the last launch, the script compares the stdout checksum and a SHA-256 digest of output paths and bytes with OpenJDK. It empties the output folder before each runtime and requires Grammatica's generated Java files and Kanzi's compressed file to be nonempty. A nonzero exit fails the run. Stderr goes to the run log; earlier launches are not compared byte for byte.
- Grammatica reads the grammar file fetched from its pinned source commit. Kanzi compresses 6,000,000 bytes of deterministic text with one worker and overwrites its output on every run. Only Kanzi's printed elapsed time is masked in the stdout check.
