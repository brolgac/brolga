# 0121: A security defect in a released version is fixed forward and announced

- Status: adopted
- Date: 2026-12-13

## Decision

Approved by the owner on 2026-12-13 (issue [#223](https://github.com/brolgac/brolga/issues/223)). It applies from the first public release. Until then the tracker is as visible as the project, and nothing more is done.

| Question | Rule |
| --- | --- |
| What counts | A defect in the runtime or library of a built program that breaks memory safety, discloses addresses, or lets a privileged program be steered by its caller. Also wrong code from `javac` output that makes a built program memory-unsafe. |
| Hostile class files and jars | Building is safe, running is not. The compiler never executes code from its input and writes only its outputs, on any input. A crash or a hang on hostile input is a plain bug. A program built from class files a user does not trust is untrusted code, as on a JVM. |
| Rating | By kind of failure, with the table below. No CVSS or SSVC score decides anything. |
| Where a user learns of it | A GitHub security advisory on the repository that names the affected versions, a line in the fixing release's notes, and a banner on each affected release. |
| Private reports | GitHub private vulnerability reporting, switched on when the repository becomes public. No email address. |
| Which versions get a fix | The latest release only, as a new release cut as soon as the fix has passed the full verify. No backports before 1.0. |
| Recall | None. Each affected release stays, with a short banner at the top of its GitHub release page and of its notes file on `main`: do not use, the fixed version, a link to the advisory. Nothing else in those notes changes. The assets are deleted only when the archive itself is harmful to install. |
| Who decides | The owner. The reviewer proposes the kind, with its evidence, in a draft advisory; the owner publishes it. |

The kinds, with what each triggers:

| Kind | Example | Answer |
| --- | --- | --- |
| Wrong answer or crash on supported input | issue [#208](https://github.com/brolgac/brolga/issues/208) | Holds a release (decision 0106). Tracker and notes. |
| Memory safety or security in a built program | issues [#209](https://github.com/brolgac/brolga/issues/209), [#210](https://github.com/brolgac/brolga/issues/210), [#222](https://github.com/brolgac/brolga/issues/222) | Holds a release. In a public release: advisory, new release, banner. |
| Unsupported input accepted silently | issues [#225](https://github.com/brolgac/brolga/issues/225), [#205](https://github.com/brolgac/brolga/issues/205), [#211](https://github.com/brolgac/brolga/issues/211) | Fixed by refusing or reporting the input. Named in the notes if it ships. |
| Differs from the JVM in a documented corner | issues [#194](https://github.com/brolgac/brolga/issues/194), [#207](https://github.com/brolgac/brolga/issues/207) | Named in the notes. |

Only the second kind is a security defect under this record.

A report is acknowledged within three days.

## Context

Issues [#210](https://github.com/brolgac/brolga/issues/210) and [#222](https://github.com/brolgac/brolga/issues/222) were found in [0.0.3](https://github.com/brolgac/brolga/milestone/10) after it was released. The owner ruled then that the notes of a past release are not edited each time a defect turns up. Before the first public release a written process was wanted: the project asks people to install it on their machines, even though nobody should rely on it before 1.0.

This record narrows that ruling. Past notes still stay as they are for any defect that is not a security defect of the second kind. For one that is, the affected release gets the banner, because the release page is where a person about to download the archive lands, and an advisory does not reach them.

## The options weighed

- **Scope of hostile input.** Treat all compiler input as trusted. Declined: promising that a build runs no code from its input costs little, since the compiler is safe Rust and annotation processors are off. Treat a crash or hang on hostile input as a security defect. Declined: no surveyed compiler does, and no user builds untrusted class files as a service.
- **Rating by a standard score.** Declined on the evidence below.
- **Recall by deleting the archive.** Declined: it does not reach a user who already installed it, it breaks a pinned build or a lockfile with "not found" and no explanation, new installs already follow the latest release, and the archive is needed to reproduce the defect. Demoting an affected release to a pre-release was also raised and declined by the owner.
- **Backports.** Declined before 1.0: one supported version is what a pre-1.0 project can verify.

## Evidence

A survey on 2026-12-13 of the published security policies of Rust, LLVM, GCC, Wasmtime, Go and GraalVM, each read from the project's own pages. Three sources were fetched a second time by the reviewer and held: GCC's `SECURITY.txt`, Wasmtime's page on what is a security vulnerability, and the page for mise's github backend.

- Rust, LLVM and GCC treat compiler input as trusted; GCC and LLVM say to sandbox a build of untrusted sources. Go states that building an attacker-controlled program should be safe even when running it is not, which is the line adopted here.
- Wrong code alone is not a security defect for Rust, LLVM or Wasmtime. It becomes one when the built program is exploitable (LLVM, GCC) or a sandbox is broken (Wasmtime).
- None of the six documents a recall. Go leaves a bad release listed with "should not be used". Wasmtime's vulnerable versions of 2026 remain downloadable beside their patch releases.
- Support is short everywhere: Rust the latest stable, Go two major releases, Wasmtime two to four recent versions. Wasmtime gives release candidates no advisories.
- The four worked examples of issue [#223](https://github.com/brolgac/brolga/issues/223) were rated with CVSS 4.0, CVSS 3.1 and the SSVC supplier tree, by one rater. All three ranked them in the reverse order of decision 0106: issue [#205](https://github.com/brolgac/brolga/issues/205) High (7.1 and 7.0) and "scheduled", issues [#209](https://github.com/brolgac/brolga/issues/209), [#210](https://github.com/brolgac/brolga/issues/210) and [#222](https://github.com/brolgac/brolga/issues/222) Low (2.0 to 3.6) and "defer". One metric choice moved issue [#209](https://github.com/brolgac/brolga/issues/209) from 2.0 to 7.3 with no new fact. Neither scheme has an outcome that means "hold a release".
- Published agreement between raters is poor: the SSVC pilot reported a kappa of 0.23 for the supplier role's outcome, and a CVSS study found near-zero agreement on one metric. No study was found for the OWASP method.
- GitHub's documents: private vulnerability reporting is a setting of a public repository; a repository advisory can name affected versions for a project in no package registry; publishing one does not need a CVE.
- mise leaves out releases GitHub marks as pre-releases unless the user opts in, and lists only releases with an asset (issue [#224](https://github.com/brolgac/brolga/issues/224) settles what that means for the install command).

## What is given up

- A user on an older release gets no fix for that release and must move to the latest.
- No CVE number unless someone asks GitHub for one.
- A hostile class file that hangs or crashes the compiler is fixed as an ordinary bug.
- An advisory may carry a CVSS vector because the form has the field. Nothing here depends on it.

## What would reopen it

- A user who builds class files they do not trust as a service, which makes a compiler hang a denial of service.
- 1.0, where a support window for older releases becomes a fair expectation.
- A second maintainer, which makes a private response group possible.
- A defect that the kinds table sorts wrongly.
