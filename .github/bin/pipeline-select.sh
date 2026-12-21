#!/usr/bin/env bash
# Выбирает один проверенный PR в активную релизную ветку.
set -euo pipefail

R="${GITHUB_REPOSITORY:?нужен GITHUB_REPOSITORY}"
DRY="${DRY_RUN:-false}"
RUN_URL="${GITHUB_RUN_URL:-}"
weekly_base=$(python3 .github/bin/release_flow.py active)
phase_base=$(python3 .github/bin/release_flow.py active --phase-six)

out() {
  if [ -n "${GITHUB_OUTPUT:-}" ]; then echo "$1" >> "$GITHUB_OUTPUT"; else echo "OUTPUT $1"; fi
}

BOT_COMMITTER="github-actions[bot]"

# Перестроить ветку PR на свежий master, выбросив коммиты влитого #M. Печатает новый head.
# В отдельном worktree: переключение веток в текущей папке подменило бы и этот выполняемый скрипт.
restack() {
  local pr="$1" branch="$2" head="$3" dep_head="$4" wt rc=0
  git fetch -q origin "$BASE" "+refs/heads/${branch}:refs/remotes/origin/${branch}"
  wt=$(mktemp -d)
  git worktree add -q --detach "$wt" "$head" >&2
  if git -C "$wt" -c user.name="$BOT_COMMITTER" -c user.email="41898282+github-actions[bot]@users.noreply.github.com" \
      rebase -q --onto "origin/$BASE" "$dep_head" >&2; then
    git -C "$wt" push -q --force-with-lease="${branch}:${head}" origin "HEAD:refs/heads/${branch}" >&2
    git -C "$wt" rev-parse HEAD
  else
    git -C "$wt" rebase --abort >&2 || true
    rc=1
  fi
  git worktree remove --force "$wt" >&2
  return "$rc"
}

mark_conflict() {
  local pr="$1" reason="$2"
  echo "  #$pr: $reason → pipeline:conflict"
  [ "$DRY" = "true" ] && return 0
  gh pr edit "$pr" -R "$R" --add-label pipeline:conflict >/dev/null
  gh pr comment "$pr" -R "$R" --body "🤖 pipeline-merge: $reason. Автомерж для этого PR остановлен (метка \`pipeline:conflict\`). ${RUN_URL}" >/dev/null
}

halt=$(gh api --paginate "repos/$R/issues?state=open&labels=pipeline%3Ahalt&per_page=100" \
  --jq '.[] | select(.state != "closed") | "#\(.number) \(.title)"')
if [ -n "$halt" ]; then
  echo "⛔ Автомерж остановлен открытым issue pipeline:halt: $halt"
  exit 0
fi

active_deploys=$(gh run list -R "$R" --workflow production-release.yml --limit 20 --json status \
  --jq '[.[] | select(.status != "completed")] | length')
if [ "$active_deploys" != "0" ]; then
  echo "⏳ Идёт деплой ($active_deploys) — мерж после его завершения."
  exit 0
fi

# Все открытые PR и фильтр меток в jq: gh pr list --label отдаёт данные с задержкой индекса,
# и прогон по событию labeled не видел PR с только что поставленной меткой (LFPT-0587).
list_ready() {
  local BASE="$1"
  gh pr list -R "$R" --state open --base "$BASE" --limit 200 --json number,createdAt,isDraft,labels,isCrossRepository |
  jq -r '[ .[] | select((.isDraft or .isCrossRepository) | not)
               | ([.labels[].name]) as $l
               | select(($l | index("pipeline")) and ($l | index("pipeline:ready")))
               | select(($l | index("pipeline:conflict")) or ($l | index("pipeline:deploy-failed")) | not) ]
         | sort_by(.createdAt) | .[].number'
}
candidates=$(list_ready "$phase_base")
if [[ "$weekly_base" != "$phase_base" ]]; then
  weekly_candidates=$(list_ready "$weekly_base")
  candidates+=" ${weekly_candidates}"
fi

if [[ -z "${candidates//[[:space:]]/}" ]]; then
  echo "ℹ️ Нет PR с pipeline + pipeline:ready."
  exit 0
fi

for pr in $candidates; do
  info=$(gh pr view "$pr" -R "$R" --json title,body,headRefOid,headRefName,baseRefName,mergeable)
  BASE=$(python3 .github/bin/release_flow.py active --pr "$pr")
  if [[ "$(jq -r .baseRefName <<<"$info")" != "$BASE" ]]; then
    echo "  #$pr: ожидается перенос в $BASE."
    continue
  fi
  title=$(jq -r .title <<<"$info")
  head=$(jq -r .headRefOid <<<"$info")
  branch=$(jq -r .headRefName <<<"$info")
  mergeable=$(jq -r .mergeable <<<"$info")

  # Ветку, перестроенную оркестратором, проверит повторный CI кандидата.
  committer=$(gh api "repos/$R/commits/$head" --jq '.commit.committer.name')
  if [ "$committer" != "$BOT_COMMITTER" ]; then
    build=$(gh api "repos/$R/commits/$head/check-runs?per_page=100" |
      jq -r '[ .check_runs[] | select(.name == "build") ] | sort_by(.started_at) | last | .conclusion // "pending"')
    if [ "$build" != "success" ]; then
      echo "  #$pr: build на $head — ${build}, ждём."
      continue
    fi
  fi

  dep=$(jq -r '.body // ""' <<<"$info" | sed -nE 's/^[[:space:]]*Depends-On:[[:space:]]*#([0-9]+).*/\1/p' | head -n1)
  if [ -n "$dep" ]; then
    dep_info=$(gh pr view "$dep" -R "$R" --json state,mergeCommit,headRefOid)
    dep_state=$(jq -r .state <<<"$dep_info")
    if [ "$dep_state" != "MERGED" ]; then
      echo "  #$pr: ждёт #$dep (состояние $dep_state)."
      continue
    fi
    dep_sha=$(jq -r '.mergeCommit.oid // ""' <<<"$dep_info")
    if [[ -z "$dep_sha" ]] || ! git merge-base --is-ancestor "$dep_sha" "origin/$BASE"; then
      echo "  #$pr: #$dep влит, но ещё не включён в $BASE — ждём."
      continue
    fi
  fi

  verify_ref="refs/pull/${pr}/merge"
  restacked=false
  if [ -n "$dep" ]; then
    dep_head=$(jq -r .headRefOid <<<"$dep_info")
    git fetch -q origin "+refs/heads/${branch}:refs/remotes/origin/${branch}"
    if git cat-file -e "${dep_head}^{commit}" 2>/dev/null && git merge-base --is-ancestor "$dep_head" "$head"; then
      if [ "$DRY" = "true" ]; then
        echo "  #$pr: перестроил бы ветку ${branch} на $BASE без коммитов #$dep (dry run)."
      elif new_head=$(restack "$pr" "$branch" "$head" "$dep_head"); then
        echo "  #$pr: ветка ${branch} перестроена на $BASE без коммитов #$dep: ${head::7} → ${new_head::7}."
        gh pr comment "$pr" -R "$R" --body "🤖 pipeline-merge: #$dep влит — ветка перестроена на $BASE без его коммитов (\`${head::7}\` → \`${new_head::7}\`), дальше проверка на актуальной базе и мерж. ${RUN_URL}" >/dev/null
        head="$new_head"
        verify_ref="$new_head"
        restacked=true
      else
        mark_conflict "$pr" "не удалось перенести коммиты PR на $BASE после мержа #$dep (git rebase --onto: конфликт)"
        continue
      fi
    fi
  fi

  if [ "$restacked" = "false" ]; then
    case "$mergeable" in
      MERGEABLE) ;;
      CONFLICTING) mark_conflict "$pr" "конфликт с $BASE"; continue ;;
      *) echo "  #$pr: GitHub ещё считает mergeable ($mergeable) — следующий прогон."; continue ;;
    esac
  fi

  base=$(gh api "repos/$R/commits/$BASE" --jq .sha)

  if [[ "$restacked" == false ]]; then
    merge=$(gh api "repos/$R/pulls/$pr" --jq .merge_commit_sha)
    [[ "$merge" =~ ^[0-9a-f]{40}$ ]] || continue
    parents=$(gh api "repos/$R/git/commits/$merge" --jq '[.parents[].sha] | join(" ")')
    if [[ "$parents" != "$base $head" ]]; then
      echo "  #$pr: GitHub ещё не подготовил ревизию слияния с $BASE на $base."
      continue
    fi
    verify_ref="$merge"
  fi

  echo "✅ Кандидат: #$pr «${title}» (head $head, база $BASE $base)"
  out "pr=$pr"
  out "title=$title"
  out "head_sha=$head"
  out "base_sha=$base"
  out "base=$BASE"
  out "verify_ref=$verify_ref"
  # Старые релизные ветки продолжают проходить закреплённый полный регламент.
  if [[ "$BASE" != "$phase_base" ]] && git cat-file -e "$base:.github/workflows/pr-scoped.yml" 2>/dev/null; then
    out "scoped=true"
  else
    out "scoped=false"
  fi
  out "restacked=$restacked"
  exit 0
done

echo "ℹ️ Готовых к мержу PR нет."
