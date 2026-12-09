<script setup lang="ts">
import { computed, onMounted, reactive, ref, watch } from 'vue'
import { Inbox, LoaderCircle, RefreshCw, Search, ShieldOff, Eye } from '@lucide/vue'
import { toast } from 'vue-sonner'
import { Button } from '@/components/ui/button'
import { Input } from '@/components/ui/input'
import { Label } from '@/components/ui/label'
import { Textarea } from '@/components/ui/textarea'
import { Checkbox } from '@/components/ui/checkbox'
import { Alert, AlertDescription } from '@/components/ui/alert'
import {
  Select,
  SelectContent,
  SelectItem,
  SelectTrigger,
  SelectValue,
} from '@/components/ui/select'
import {
  Table,
  TableBody,
  TableCell,
  TableHead,
  TableHeader,
  TableRow,
} from '@/components/ui/table'
import {
  Sheet,
  SheetContent,
  SheetDescription,
  SheetHeader,
  SheetTitle,
} from '@/components/ui/sheet'
import {
  Dialog,
  DialogContent,
  DialogDescription,
  DialogFooter,
  DialogHeader,
  DialogTitle,
} from '@/components/ui/dialog'
import {
  AlertDialog,
  AlertDialogAction,
  AlertDialogCancel,
  AlertDialogContent,
  AlertDialogDescription,
  AlertDialogFooter,
  AlertDialogHeader,
  AlertDialogTitle,
} from '@/components/ui/alert-dialog'
import {
  Pagination,
  PaginationContent,
  PaginationEllipsis,
  PaginationItem,
  PaginationNext,
  PaginationPrevious,
} from '@/components/ui/pagination'
import { getAdminUser, revealUserPhone, searchUsers, updateUserStatus } from '@/api/users'
import {
  userText,
  statusActionFailureMessage,
  userActionErrorMessage,
  userListErrorMessage,
} from '@/lib/user-error'
import {
  displayMaskedPhone,
  maxRevealReasonLength,
  normalizeRevealReason,
  revealReasonIssue,
  userStatusLabel,
} from '@/lib/user-fields'
import { buildUserQuery, clampPage, hasUserConditions, type UserFilters } from '@/lib/user-query'
import { formatShanghaiDateTime } from '@/lib/shanghai-time'
import { useAuthStore } from '@/stores/auth'
import type { AdminUserItem, UserStatus } from '@/types/api'

const auth = useAuthStore()
const emptyFilters = (): UserFilters => ({
  id: '',
  phone: '',
  nickname: '',
  accountKeyword: '',
  status: 'ALL',
})
const filters = reactive<UserFilters>(emptyFilters())
const applied = reactive<UserFilters>(emptyFilters())
const page = reactive({ pageNum: 1, pageSize: 20 })
const rows = ref<AdminUserItem[]>([])
const total = ref(0)
const loading = ref(true)
const loaded = ref(false)
const loadError = ref('')
let loadSequence = 0

const hasFilters = computed(() => hasUserConditions(applied))

const drawerVisible = ref(false)
const detailLoading = ref(false)
const detail = ref<AdminUserItem | null>(null)
const detailError = ref('')
let detailSequence = 0

const revealOpen = ref(false)
const revealReason = ref('')
const revealAcknowledged = ref(false)
const revealError = ref('')
const revealing = ref(false)
const revealedPhone = ref<string | null>(null)
let revealSequence = 0

const statusOpen = ref(false)
const statusTarget = ref<AdminUserItem | null>(null)
const statusSaving = ref(false)
const nextStatus = computed<UserStatus>(() =>
  statusTarget.value?.status === 'DISABLED' ? 'NORMAL' : 'DISABLED',
)
const statusActionLabel = computed(() => (nextStatus.value === 'DISABLED' ? '禁用' : '恢复'))

function formatTime(value: string | null): string {
  if (!value) return '—'
  const date = new Date(value)
  return Number.isNaN(date.getTime()) ? '—' : formatShanghaiDateTime(date)
}

function isSelf(row: AdminUserItem): boolean {
  return auth.identity?.userId === row.id
}

async function load() {
  const sequence = ++loadSequence
  loading.value = true
  loadError.value = ''
  try {
    const result = await searchUsers(buildUserQuery(applied, page))
    if (sequence !== loadSequence) return
    const clamped = clampPage(page.pageNum, page.pageSize, result.total)
    if (clamped.pageNum !== page.pageNum) {
      page.pageNum = clamped.pageNum
      void load()
      return
    }
    rows.value = result.items
    total.value = result.total
    loaded.value = true
  } catch (error) {
    if (sequence !== loadSequence) return
    rows.value = []
    total.value = 0
    loadError.value = userListErrorMessage(error)
  } finally {
    if (sequence === loadSequence) loading.value = false
  }
}

function applyFilters() {
  Object.assign(applied, filters)
  page.pageNum = 1
  void load()
}

function resetFilters() {
  Object.assign(filters, emptyFilters())
  applyFilters()
}

function changePageSize(value: unknown) {
  Object.assign(page, clampPage(1, Number(value)))
  void load()
}

function clearReveal() {
  revealSequence++
  revealedPhone.value = null
  revealOpen.value = false
  revealReason.value = ''
  revealAcknowledged.value = false
  revealError.value = ''
}

watch(drawerVisible, (open) => {
  if (!open) clearReveal()
})

async function openDetail(row: AdminUserItem) {
  const sequence = ++detailSequence
  clearReveal()
  drawerVisible.value = true
  detailLoading.value = true
  detailError.value = ''
  detail.value = null
  try {
    const result = await getAdminUser(row.id)
    if (result.id !== row.id) throw new Error(userText.detailFailed)
    if (sequence === detailSequence) detail.value = result
  } catch (error) {
    if (sequence === detailSequence)
      detailError.value = userActionErrorMessage(error, userText.detailFailed)
  } finally {
    if (sequence === detailSequence) detailLoading.value = false
  }
}

function openReveal() {
  revealReason.value = ''
  revealAcknowledged.value = false
  revealError.value = ''
  revealOpen.value = true
}

async function confirmReveal() {
  const issue = revealReasonIssue(revealReason.value)
  if (issue === 'empty') {
    revealError.value = '请输入查看用途'
    return
  }
  if (issue === 'too-long') {
    revealError.value = `用途最多 ${maxRevealReasonLength} 字`
    return
  }
  if (!revealAcknowledged.value) {
    revealError.value = `请确认「${userText.auditNotice}」`
    return
  }
  const target = detail.value
  if (!target || revealing.value) return
  const sequence = ++revealSequence
  revealing.value = true
  revealError.value = ''
  try {
    const result = await revealUserPhone(target.id, normalizeRevealReason(revealReason.value))
    if (sequence === revealSequence && result.id === target.id) {
      revealedPhone.value = result.phone
      revealOpen.value = false
    }
  } catch (error) {
    if (sequence === revealSequence)
      revealError.value = userActionErrorMessage(error, userText.revealFailed)
  } finally {
    if (sequence === revealSequence) revealing.value = false
  }
}

function openStatus(row: AdminUserItem) {
  statusTarget.value = row
  statusOpen.value = true
}

async function confirmStatus() {
  const target = statusTarget.value
  if (!target || statusSaving.value) return
  statusSaving.value = true
  try {
    const receipt = await updateUserStatus(target.id, nextStatus.value)
    if (receipt.id !== target.id) throw new Error('状态回执与目标用户不一致。')
    rows.value = rows.value.map((row) =>
      row.id === receipt.id ? { ...row, status: receipt.status } : row,
    )
    if (detail.value?.id === receipt.id) detail.value = { ...detail.value, status: receipt.status }
    toast.success(
      receipt.status === target.status
        ? userText.alreadyCurrent
        : receipt.status === 'DISABLED'
          ? userText.disabled
          : userText.restored,
    )
    statusOpen.value = false
  } catch (error) {
    toast.error(statusActionFailureMessage(error))
    statusOpen.value = false
  } finally {
    statusSaving.value = false
  }
}

onMounted(load)
</script>

<template>
  <div class="users-page page-enter">
    <div class="page-head">
      <div>
        <h1>用户管理</h1>
        <p>查找普通用户、受控查看资料并管理启用状态。</p>
      </div>
    </div>

    <section class="summary-strip" aria-label="用户统计" aria-live="polite">
      <div>
        <span>匹配用户</span><strong>{{ loading || loadError ? '—' : total }}</strong
        ><small>位</small>
      </div>
      <div>
        <span>筛选范围</span><strong>{{ hasFilters ? '已筛选' : '全部' }}</strong>
      </div>
    </section>

    <section class="panel" aria-label="用户列表">
      <div class="panel-top">
        <h2>普通用户</h2>
        <span class="panel-note">按创建时间倒序 · 仅展示掩码手机号</span>
      </div>
      <form class="filters" @submit.prevent="applyFilters">
        <Input v-model="filters.id" placeholder="用户 ID" aria-label="用户 ID" />
        <Input v-model="filters.phone" placeholder="完整手机号" aria-label="完整手机号" />
        <Input v-model="filters.nickname" placeholder="昵称" aria-label="昵称" />
        <Input v-model="filters.accountKeyword" placeholder="账户关键词" aria-label="账户关键词" />
        <Select v-model="filters.status">
          <SelectTrigger class="status-select" aria-label="用户状态">
            <SelectValue placeholder="全部状态" />
          </SelectTrigger>
          <SelectContent>
            <SelectItem value="ALL">全部状态</SelectItem>
            <SelectItem value="NORMAL">正常</SelectItem>
            <SelectItem value="DISABLED">已禁用</SelectItem>
          </SelectContent>
        </Select>
        <Button type="submit" variant="outline" class="query-button" :disabled="loading"
          ><Search />查询</Button
        >
        <Button
          type="button"
          variant="outline"
          size="icon"
          class="reset-button"
          aria-label="重置筛选"
          title="重置筛选"
          @click="resetFilters"
          ><RefreshCw
        /></Button>
      </form>

      <div class="table-region" :aria-busy="loading">
        <Table class="user-table">
          <TableHeader>
            <TableRow>
              <TableHead class="id-col">ID</TableHead>
              <TableHead class="account-col">账户</TableHead>
              <TableHead class="nickname-col">昵称</TableHead>
              <TableHead class="phone-col">掩码手机</TableHead>
              <TableHead class="status-col">状态</TableHead>
              <TableHead class="date-col">创建时间</TableHead>
              <TableHead class="action-col">操作</TableHead>
            </TableRow>
          </TableHeader>
          <TableBody>
            <TableRow v-if="loading">
              <TableCell :colspan="7">
                <div class="loading-state" role="status" aria-live="polite">
                  <LoaderCircle class="spin" :size="17" /><span>正在加载用户…</span>
                </div>
              </TableCell>
            </TableRow>
            <template v-else-if="rows.length">
              <TableRow v-for="row in rows" :key="row.id" class="data-row">
                <TableCell class="user-id">{{ row.id }}</TableCell>
                <TableCell>{{ row.account }}</TableCell>
                <TableCell>{{ row.nickname || '—' }}</TableCell>
                <TableCell class="masked">{{ displayMaskedPhone(row.phoneMasked) }}</TableCell>
                <TableCell>
                  <span class="status-pill" :class="{ disabled: row.status === 'DISABLED' }">
                    <i aria-hidden="true" />{{ userStatusLabel(row.status) }}
                  </span>
                </TableCell>
                <TableCell class="created">{{ formatTime(row.createdAt) }}</TableCell>
                <TableCell>
                  <div class="row-actions">
                    <Button variant="link" size="sm" @click="openDetail(row)">详情</Button>
                    <Button
                      v-if="!isSelf(row)"
                      variant="link"
                      size="sm"
                      :class="row.status === 'NORMAL' ? 'danger-link' : 'restore-link'"
                      @click="openStatus(row)"
                    >
                      {{ row.status === 'NORMAL' ? '禁用' : '恢复' }}
                    </Button>
                    <span v-else class="self-mark">本人</span>
                  </div>
                </TableCell>
              </TableRow>
            </template>
            <TableRow v-else>
              <TableCell :colspan="7">
                <div class="empty-state">
                  <div class="empty-icon"><Inbox /></div>
                  <h2>
                    {{
                      loadError
                        ? '暂时无法加载用户'
                        : hasFilters
                          ? '没有找到匹配的用户'
                          : '还没有普通用户'
                    }}
                  </h2>
                  <p>
                    {{
                      loadError ||
                      (hasFilters ? '试试其他条件，或清除筛选条件。' : '当前没有可管理的普通用户。')
                    }}
                  </p>
                  <Button v-if="loadError" variant="outline" @click="load"
                    ><RefreshCw />重新加载</Button
                  >
                  <Button v-else-if="hasFilters" variant="outline" @click="resetFilters">{{
                    userText.clearFilters
                  }}</Button>
                </div>
              </TableCell>
            </TableRow>
          </TableBody>
        </Table>
      </div>

      <div class="list-footer">
        <span aria-live="polite">{{
          loadError ? '列表加载失败' : loading && !loaded ? '正在加载用户…' : `共 ${total} 位用户`
        }}</span>
        <div class="pagination-group">
          <Select :model-value="String(page.pageSize)" @update:model-value="changePageSize">
            <SelectTrigger class="page-size" aria-label="每页用户数"><SelectValue /></SelectTrigger>
            <SelectContent>
              <SelectItem value="10">10 条 / 页</SelectItem>
              <SelectItem value="20">20 条 / 页</SelectItem>
              <SelectItem value="50">50 条 / 页</SelectItem>
            </SelectContent>
          </Select>
          <Pagination
            v-slot="{ page: currentPage }"
            v-model:page="page.pageNum"
            :items-per-page="page.pageSize"
            :total="total"
            :sibling-count="1"
            :disabled="loading"
            show-edges
            @update:page="load"
          >
            <PaginationContent v-slot="{ items }">
              <PaginationPrevious aria-label="上一页" />
              <template v-for="(item, index) in items" :key="index">
                <PaginationItem
                  v-if="item.type === 'page'"
                  :value="item.value"
                  :is-active="item.value === currentPage"
                  :class="{ 'current-page': item.value === currentPage }"
                  >{{ item.value }}</PaginationItem
                >
                <PaginationEllipsis v-else />
              </template>
              <PaginationNext aria-label="下一页" />
            </PaginationContent>
          </Pagination>
        </div>
      </div>
    </section>

    <div class="below-note">
      <span><ShieldOff :size="13" />完整手机号仅通过受控揭示返回，查看行为记入审计日志。</span>
      <span>时间按北京时间显示</span>
    </div>

    <Sheet v-model:open="drawerVisible">
      <SheetContent class="detail-sheet">
        <SheetHeader>
          <SheetTitle>用户详情</SheetTitle>
          <SheetDescription>默认仅展示列表字段；完整手机号需单独揭示。</SheetDescription>
        </SheetHeader>
        <div class="sheet-body">
          <div v-if="detailLoading" class="detail-loading" role="status" aria-live="polite">
            <LoaderCircle class="spin" :size="17" /><span>正在读取用户资料…</span>
          </div>
          <Alert v-else-if="detailError" variant="destructive">
            <AlertDescription>{{ detailError }}</AlertDescription>
          </Alert>
          <template v-else-if="detail">
            <p class="detail-id">USER {{ detail.id }}</p>
            <dl class="detail-meta">
              <div>
                <dt>账户</dt>
                <dd>{{ detail.account }}</dd>
              </div>
              <div>
                <dt>昵称</dt>
                <dd>{{ detail.nickname || '—' }}</dd>
              </div>
              <div>
                <dt>状态</dt>
                <dd>{{ userStatusLabel(detail.status) }}</dd>
              </div>
              <div>
                <dt>掩码手机</dt>
                <dd>{{ displayMaskedPhone(detail.phoneMasked) }}</dd>
              </div>
              <div>
                <dt>创建时间</dt>
                <dd>{{ formatTime(detail.createdAt) }}</dd>
              </div>
              <div>
                <dt>更新时间</dt>
                <dd>{{ formatTime(detail.updatedAt) }}</dd>
              </div>
            </dl>
            <section class="detail-section">
              <h3>手机号</h3>
              <p v-if="revealedPhone !== null" class="revealed-phone">{{ revealedPhone }}</p>
              <p v-else class="masked-phone">{{ displayMaskedPhone(detail.phoneMasked) }}</p>
              <Button variant="outline" size="sm" @click="openReveal">
                <Eye />查看完整手机号
              </Button>
              <p class="field-hint">{{ userText.auditNotice }}，用途必填。</p>
            </section>
          </template>
        </div>
      </SheetContent>
    </Sheet>

    <Dialog v-model:open="revealOpen">
      <DialogContent class="reveal-dialog">
        <DialogHeader>
          <DialogTitle>查看完整手机号</DialogTitle>
          <DialogDescription>请填写本次查看用途，提交后记入审计日志。</DialogDescription>
        </DialogHeader>
        <form @submit.prevent="confirmReveal">
          <Label for="reveal-reason" class="field-label">查看用途</Label>
          <Textarea
            id="reveal-reason"
            v-model="revealReason"
            placeholder="例如：核对报名信息"
            rows="3"
            :aria-invalid="Boolean(revealError)"
            @input="revealError = ''"
          />
          <p v-if="revealError" class="field-error" role="alert">{{ revealError }}</p>
          <p class="dialog-hint">1–{{ maxRevealReasonLength }} 字，按去首尾空白后的内容校验。</p>
          <label class="acknowledgement">
            <Checkbox
              :checked="revealAcknowledged"
              @update:checked="revealAcknowledged = $event === true"
            />
            <span>{{ userText.auditNotice }}</span>
          </label>
          <DialogFooter class="mt-6">
            <Button
              type="button"
              variant="outline"
              :disabled="revealing"
              @click="revealOpen = false"
              >取消</Button
            >
            <Button type="submit" :disabled="revealing">
              <LoaderCircle v-if="revealing" class="spin" />{{
                revealing ? '正在读取…' : '确认查看'
              }}
            </Button>
          </DialogFooter>
        </form>
      </DialogContent>
    </Dialog>

    <AlertDialog v-model:open="statusOpen">
      <AlertDialogContent>
        <AlertDialogHeader>
          <AlertDialogTitle
            >{{ statusActionLabel }}用户「{{ statusTarget?.account }}」？</AlertDialogTitle
          >
          <AlertDialogDescription>
            禁用后下一次受保护请求即被拒绝；已受理任务继续，历史保留；恢复后仍需重新登录。
          </AlertDialogDescription>
        </AlertDialogHeader>
        <AlertDialogFooter>
          <AlertDialogCancel :disabled="statusSaving">取消</AlertDialogCancel>
          <AlertDialogAction
            :class="nextStatus === 'DISABLED' ? 'bg-destructive hover:bg-destructive/90' : ''"
            :disabled="statusSaving"
            @click="confirmStatus"
            >{{ statusSaving ? '正在处理…' : `确认${statusActionLabel}` }}</AlertDialogAction
          >
        </AlertDialogFooter>
      </AlertDialogContent>
    </AlertDialog>
  </div>
</template>

<style scoped>
.page-head {
  display: flex;
  align-items: center;
  justify-content: space-between;
  gap: 20px;
  margin-bottom: 26px;
}
h1 {
  margin: 0 0 6px;
  font-size: 28px;
  line-height: 1.3;
  font-weight: 750;
  letter-spacing: -1px;
}
.page-head p {
  margin: 0;
  color: var(--muted-text);
  font-size: 12px;
}
.summary-strip {
  display: flex;
  align-items: center;
  min-height: 58px;
  margin-bottom: 16px;
  border: 1px solid var(--border);
  border-radius: 12px;
  background: #fff;
}
.summary-strip > div {
  display: flex;
  align-items: center;
  gap: 12px;
  flex: 1;
  padding: 0 24px;
  border-right: 1px solid var(--border);
  color: #68717e;
  font-size: 12px;
}
.summary-strip > div:last-child {
  border-right: 0;
}
.summary-strip strong {
  color: #15191e;
  font-size: 22px;
  font-weight: 650;
  font-variant-numeric: tabular-nums;
}
.summary-strip small {
  font-size: 10px;
}
.panel {
  overflow: hidden;
  border: 1px solid var(--border);
  border-radius: 14px;
  background: #fff;
  box-shadow: 0 8px 30px -24px #35392b30;
}
.panel-top {
  display: flex;
  align-items: center;
  justify-content: space-between;
  gap: 15px;
  padding: 0 20px;
  border-bottom: 1px solid var(--border);
}
.panel-top h2 {
  margin: 0;
  height: 51px;
  display: flex;
  align-items: center;
  font-size: 13px;
  font-weight: 650;
}
.panel-note {
  font-size: 10px;
  color: #989b94;
}
.filters {
  display: flex;
  align-items: center;
  gap: 10px;
  flex-wrap: wrap;
  padding: 17px 20px;
}
.filters > input {
  width: 145px;
  height: 36px;
  font-size: 12px;
}
.status-select {
  width: 130px;
  height: 36px;
  font-size: 12px;
}
.query-button {
  height: 36px;
  font-size: 12px;
  background: #fff;
}
.reset-button {
  margin-left: auto;
  height: 36px;
  width: 36px;
  background: #fff;
}
.table-region {
  padding: 0 14px;
  min-height: 305px;
}
.user-table {
  min-width: 880px;
  font-size: 12px;
}
.user-table :deep(th) {
  height: 38px;
  padding-inline: 12px;
  background: #f8f8f5;
  color: #697180;
  font-size: 11px;
  font-weight: 550;
}
.user-table :deep(th:first-child) {
  border-radius: 7px 0 0 7px;
}
.user-table :deep(th:last-child) {
  border-radius: 0 7px 7px 0;
}
.user-table :deep(td) {
  height: 48px;
  padding: 6px 12px;
  border-color: #eeede7;
}
.user-table :deep(tr) {
  border-color: #eeede7;
}
.id-col {
  width: 12%;
}
.account-col {
  width: 17%;
}
.nickname-col {
  width: 14%;
}
.phone-col {
  width: 18%;
}
.status-col {
  width: 11%;
}
.date-col {
  width: 16%;
}
.action-col {
  width: 12%;
  text-align: right;
  padding-right: 18px !important;
}
.data-row:hover {
  background: #f3f6ff;
  box-shadow: inset 3px 0 var(--primary);
}
.user-id,
.masked,
.created {
  color: #737b87;
  font-size: 11px;
  font-variant-numeric: tabular-nums;
}
.status-pill {
  display: inline-flex;
  align-items: center;
  gap: 7px;
  color: #4c7c3a;
  font-size: 11px;
}
.status-pill i {
  width: 6px;
  height: 6px;
  border-radius: 50%;
  background: #69b556;
}
.status-pill.disabled {
  color: #b15a63;
}
.status-pill.disabled i {
  background: #c98a91;
}
.row-actions {
  display: flex;
  align-items: center;
  justify-content: flex-end;
  gap: 3px;
}
.row-actions button {
  height: 30px;
  font-size: 11px;
}
.danger-link {
  color: #b64957;
}
.restore-link {
  color: #4c7c3a;
}
.self-mark {
  padding: 0 6px;
  color: #9aa0a5;
  font-size: 10px;
}
.loading-state {
  display: flex;
  align-items: center;
  justify-content: center;
  gap: 10px;
  min-height: 280px;
  color: #68717e;
  font-size: 12px;
}
.empty-state {
  display: flex;
  align-items: center;
  flex-direction: column;
  justify-content: center;
  min-height: 280px;
  padding: 30px 20px;
  text-align: center;
}
.empty-icon {
  display: grid;
  place-items: center;
  width: 56px;
  height: 56px;
  margin-bottom: 15px;
  background: #f0f6e4;
  color: #78934e;
  border: 1px solid #e5edda;
  border-radius: 17px;
  transform: rotate(-5deg);
}
.empty-state h2 {
  margin: 0 0 8px;
  font-size: 16px;
  font-weight: 600;
}
.empty-state p {
  margin: 0 0 20px;
  max-width: 360px;
  color: #8a9088;
  font-size: 12px;
  line-height: 1.8;
}
.empty-state button {
  height: 36px;
  font-size: 12px;
}
.list-footer {
  display: flex;
  align-items: center;
  justify-content: space-between;
  gap: 15px;
  padding: 17px 20px;
  color: #737b87;
  font-size: 11px;
}
.pagination-group {
  display: flex;
  align-items: center;
  gap: 15px;
}
.page-size {
  width: 104px;
  height: 32px;
  font-size: 11px;
}
.pagination-group :deep([data-slot='pagination']) {
  width: auto;
}
.pagination-group :deep([data-slot='pagination-item']),
.pagination-group :deep([data-slot='pagination-next']),
.pagination-group :deep([data-slot='pagination-previous']) {
  min-width: 31px;
  width: 31px;
  height: 31px;
  border-radius: 7px;
  font-size: 11px;
}
.pagination-group :deep(.current-page) {
  border-color: var(--primary);
  background: var(--primary);
  color: #fff;
}
.below-note {
  display: flex;
  align-items: center;
  justify-content: space-between;
  gap: 15px;
  margin: 17px 1px;
  color: #92978e;
  font-size: 10px;
}
.below-note > span:first-child {
  display: flex;
  align-items: center;
  gap: 7px;
}
.sheet-body {
  flex: 1;
  overflow-y: auto;
  padding: 4px 28px 28px;
}
.detail-loading {
  display: flex;
  align-items: center;
  justify-content: center;
  gap: 10px;
  min-height: 200px;
  color: #68717e;
  font-size: 12px;
}
.detail-id {
  color: #8a9088;
  font-size: 10px;
  letter-spacing: 1px;
}
.detail-meta {
  display: grid;
  grid-template-columns: 1fr 1fr;
  gap: 22px;
  margin: 16px 0 0;
  padding: 24px 0;
  border-block: 1px solid var(--border);
}
.detail-meta dt {
  margin-bottom: 7px;
  color: #8a9088;
  font-size: 11px;
}
.detail-meta dd {
  font-size: 13px;
  overflow-wrap: anywhere;
}
.detail-section {
  margin-top: 25px;
}
.detail-section h3 {
  margin: 0 0 10px;
  font-size: 13px;
  font-weight: 650;
}
.detail-section p {
  margin: 0 0 12px;
  color: #737b87;
  font-size: 12px;
}
.detail-section .revealed-phone {
  color: #15191e;
  font-size: 16px;
  font-variant-numeric: tabular-nums;
}
.detail-section button {
  font-size: 12px;
}
.field-hint,
.dialog-hint {
  margin: 10px 0 0;
  color: #8a9088;
  font-size: 11px;
}
.field-error {
  margin: 8px 0 0;
  color: #b64957;
  font-size: 11px;
}
.acknowledgement {
  display: flex;
  align-items: center;
  gap: 9px;
  margin-top: 18px;
  font-size: 11px;
  color: #4a5361;
  cursor: pointer;
}
:global([data-slot='sheet-content'].detail-sheet) {
  width: min(500px, 100vw);
  max-width: 500px;
  gap: 16px;
  background: #fff;
}
:global(.detail-sheet [data-slot='sheet-header']) {
  padding: 27px 28px 20px;
  border-bottom: 1px solid var(--border);
}
:global(.detail-sheet [data-slot='sheet-description']) {
  font-size: 11px;
}
:global(.reveal-dialog) {
  border-radius: 20px;
  background: #fff;
  padding: 28px;
}
@media (max-width: 1100px) {
  .summary-strip > div {
    padding-inline: 17px;
    gap: 8px;
  }
}
@media (max-width: 760px) {
  .page-head {
    margin-bottom: 22px;
  }
  h1 {
    font-size: 26px;
  }
  .filters {
    padding: 15px 14px;
  }
  .filters > input,
  .status-select {
    flex: 1 1 45%;
    width: auto;
  }
  .reset-button {
    margin-left: 0;
  }
  .table-region {
    padding-inline: 8px;
  }
  .list-footer,
  .below-note {
    flex-wrap: wrap;
    padding: 15px 14px;
  }
  .detail-meta {
    grid-template-columns: 1fr;
  }
}
</style>
