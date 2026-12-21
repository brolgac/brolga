# 0129: The name and logo are not under the code's licences

- Status: adopted
- Date: 2026-12-14

## Decision

The logo in `docs/brand/` and the names "brolga" and "brolgac" are kept out of the `MIT OR Apache-2.0` grant that covers the code (decision 0071). Anyone may use them unchanged to refer to the project. Nobody may use them as the identity of another project or to suggest an endorsement. A fork under its own direction takes its own name and logo. `docs/brand/README.md` states the terms and the root `README.md` points to them.

The logo lives in this repository, not in one of its own, so that the README and release notes reach it by a relative path. A separate repository is worth it once there is a website or more artwork.

## Licence

- The owner decided this on 2026-12-14.
- Both code licences already leave names and marks out: the Apache License 2.0 grants no trademark rights (section 6), and MIT says nothing about them. The note makes the same true of the image files, which would otherwise fall under the grant by sitting in the tree.
- The logo was drawn by a language model at the owner's direction. Whether copyright exists in such an image is unsettled, so the terms rest on the name and the project's identity first and on copyright second.
- No trademark is registered.

## What is given up

A packager who wants a tree that is wholly under free licences has to leave `docs/brand/` out. Nothing the compiler builds or ships uses those files, and `just dist` does not include them.

## What would reopen it

- A trademark registration, which would replace the wording here with a proper policy.
- A distribution that refuses the tree because of the folder.
