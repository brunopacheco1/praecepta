#!/usr/bin/env bash
# SPDX-FileCopyrightText: Bruno Pacheco
#
# SPDX-License-Identifier: Apache-2.0

# Downloads the repositories the comparisons read, each at a fixed commit, into the directory given. Used by run.sh and
# record-hmcts.sh.
set -euo pipefail
sources=$1
# owner/repository and the commit to read
pinned='hmcts/civil-wa-task-configuration e518d234e5d4eb0ed875016e11fa3a13254e3566
hmcts/et-wa-task-configuration fa182449b8ef501c95e1f00137965994d835c4c3
hmcts/finrem-task-configuration faff0d052c741493decb0cecb37cf8c6a2e1aabc
hmcts/fpl-wa-task-configuration 2f86131e38260e8071ea79e46f8ac47288a19ddf
hmcts/ia-task-configuration 388925f6baf7196d03e997bae598b435286a5a57
hmcts/prl-wa-task-configuration 2e96d8929fc088ffd7103fc88b633aac064bf38c
hmcts/sscs-task-configuration 42bd3da11c15ecc912cc7419f96b580d06a5b720
hmcts/st-wa-task-configuration 4ca649d4ac0db504d105d07f2ea3b90ccd2aacca
CodeForPhilly/benefit-decision-toolkit 9e64a3f54369412d198b05e2fb570471828b7c9f'
while read -r repository commit; do
  clone=$sources/$repository
  if [ ! -d "$clone/.git" ]; then
    git init -q "$clone"
    git -C "$clone" remote add origin "https://github.com/$repository"
  fi
  git -C "$clone" cat-file -e "$commit^{commit}" 2> /dev/null || git -C "$clone" fetch -q --depth 1 origin "$commit"
  git -C "$clone" checkout -q "$commit"
done <<< "$pinned"
