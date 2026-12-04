#!/usr/bin/env bash
set -euo pipefail
export LC_ALL=C

usage='用法：bash scripts/herdr-prepare.sh <任务名> <卡片号>'
die() {
  printf 'herdr-prepare：%s\n' "$*" >&2
  exit 1
}

if [[ $# == 1 && ( $1 == -h || $1 == --help ) ]]; then
  printf '%s\n' "$usage"
  exit 0
fi
[[ $# == 2 ]] || die "$usage"
slug=$1
card=$2
[[ $slug =~ ^[a-z0-9]([a-z0-9-]*[a-z0-9])?$ ]] || die '任务名只能使用小写字母、数字和连字符，且须以字母或数字开头和结尾。'
case "$slug" in
  con|prn|aux|nul|com[0-9]|lpt[0-9]) die "任务名是 Windows 保留名：$slug" ;;
esac
[[ $card =~ ^c_[a-z0-9]+$ ]] || die '请提供 Alma 卡片 ID，例如 c_xrjr3o。'

root=$(pwd -P)
repo=$(git rev-parse --show-toplevel) || die '请在项目根目录运行。'
common=$(git rev-parse --path-format=absolute --git-common-dir) || die '无法确定仓库的 Git 目录。'
git_dir=$(git rev-parse --absolute-git-dir) || die '无法确定当前工作区的 Git 目录。'
[[ $repo -ef $root && $common -ef $git_dir ]] || die '请在项目的主工作区根目录运行。'

# 检查现有路径，防止被链接重定向到其他目录。
check_dir() {
  local dir=$1
  [[ ! -L $dir ]] || die "目录是符号链接：$dir"
  if [[ -e $dir ]]; then
    [[ -d $dir && $(cd -- "$dir" && pwd -P) == "$dir" ]] || die "目录被占用或重定向：$dir"
  fi
}

parent="$root/.local/herdr-worktrees"
target="$parent/$slug"
marker="$parent/$slug.card"
branch="herdr/$slug"
check_dir "$root/.local"
check_dir "$parent"
check_dir "$target"

# 占用标记在第一次绑定前写入，供后续重试核对。
owner=
if [[ -e $marker || -L $marker ]]; then
  [[ -f $marker && ! -L $marker ]] || die "任务占用标记不是普通文件：$marker"
  owner=$(<"$marker")
  [[ $owner == "$card" ]] || die "任务归属与卡片 $card 不符，请检查 $marker"
fi

base=
if [[ -d $target ]]; then
  [[ $owner == "$card" ]] || die "目标目录已存在，缺少任务占用标记：$marker"
  wt_repo=$(git -C "$target" rev-parse --show-toplevel) || die "无法识别目标工作区：$target"
  wt_common=$(git -C "$target" rev-parse --path-format=absolute --git-common-dir) || die "无法识别目标仓库：$target"
  wt_git_dir=$(git -C "$target" rev-parse --absolute-git-dir) || die "无法识别目标 Git 目录：$target"
  [[ $wt_repo -ef $target && $wt_common -ef $common && ! $wt_git_dir -ef $common ]] || die "目标目录不是本仓库的独立 worktree：$target"
  if ! IFS= read -r gitfile < "$wt_git_dir/gitdir" || [[ ! $gitfile -ef $target/.git ]]; then
    die "目标目录与 Git worktree 登记不符：$target"
  fi
  wt_ref=$(git -C "$target" symbolic-ref --quiet HEAD) || die "目标工作区未检出分支 $branch：$target"
  [[ $wt_ref == "refs/heads/$branch" ]] || die "目标工作区分支为 $wt_ref，预期为 $branch。"
else
  if git show-ref --verify --quiet "refs/heads/$branch"; then
    die "分支 $branch 已存在，但目标工作区缺失：$target"
  fi
  base=$(git rev-parse --verify 'refs/heads/main^{commit}') || die '找不到本地 main 的提交。'
fi

if command -v alma >/dev/null 2>&1; then
  alma_bin=alma
elif command -v alma.cmd >/dev/null 2>&1; then
  alma_bin=alma.cmd
elif [[ -x "$HOME/.local/bin/alma" ]]; then
  alma_bin="$HOME/.local/bin/alma"
else
  die '找不到 Alma CLI，请检查 PATH。'
fi

card_output=$("$alma_bin" board card "$card") || die "无法读取 Alma 卡片 $card。"
# 核对卡号，避免 CLI 将参数当作卡片标题。
card_header=${card_output#*$'\n'Card:}
if [[ $card_output == Card:* ]]; then
  card_header=${card_output#Card:}
fi
[[ $card_header =~ ^[[:blank:]]+$card[[:blank:]]+\" ]] || die "Alma 未返回卡片 $card。"

if [[ -n $base ]]; then
  mkdir -p -- "$root/.local" || die '无法创建 .local 目录。'
  check_dir "$root/.local"
  mkdir -p -- "$parent" || die "无法创建目录：$parent"
  check_dir "$parent"
  if [[ -z $owner ]]; then
    (set -o noclobber; printf '%s\n' "$card" > "$marker") || die "无法创建任务占用标记：$marker"
  fi
  [[ ! -e $target && ! -L $target ]] || die "目标路径已被占用：$target"
  git worktree add -b "$branch" "$target" "$base" || die "创建工作区失败，请检查 $target 和 $branch 后重试。"
fi

alma_path=$target
if command -v cygpath >/dev/null 2>&1; then
  alma_path=$(cygpath -m "$target") || die "无法转换工作区路径：$target"
fi

# 卡片详情显示的工作目录可能来自看板默认值。每次都显式设置同一个目录。
"$alma_bin" board edit "$card" --cwd "$alma_path" || die "绑定卡片 $card 失败。工作区已保留在 $alma_path，修复后可用原参数重试。"

printf '卡片 %s 的工作区为 %s（分支 %s）。\n' "$card" "$alma_path" "$branch"
printf '手动启动：\n  %q board run %s\n' "$alma_bin" "$card"
printf '若新会话启动时还未就绪，可先创建会话，再用其 ID 启动卡片一次：\n'
printf '  %q herdr new --cwd %q --agent claude --title %q\n' "$alma_bin" "$alma_path" "$slug"
printf '  %q board run %s --pane PANE_ID\n' "$alma_bin" "$card"
