/**
 * 报单比价（报价单）的协作文档模型。
 *
 * <p>权威 schema 是前端 `aries/src/views/price-compare/collab/quote-sheet-doc.ts`，本文件
 * 是它在 Node 侧的镜像；两侧字段名/结构必须逐字一致，否则物化会把「改吨位」当成无变更：</p>
 *
 * ```text
 * doc.getMap('meta')              // sheetId / version
 * doc.getMap<Y.Map>('items')      // key = itemId（服务端 mk_quote_item.id，字符串）
 *   └ Y.Map { ton?, remark? }     // 键存在才有值；"清空" = 删键
 * ```
 *
 * <p><b>只允许 ton / remark</b>：价格（网价/现货价/差价）全部实时派生且只读，进文档会造出
 * 第二份互相打架的真相源。行结构（增删行/改规格/排序）仍走 Java REST，这里不提供结构操作。</p>
 *
 * <p><b>删除语义</b>（与任务约定一致）：</p>
 * <ul>
 *   <li>格内字段被删（`ton`/`remark` 键不存在）= 「输入框被清空」→ 物化把该列写 **NULL**；</li>
 *   <li>整个 `itemId` 在 `items` 里不存在 = **不删明细行**：明细行结构归 REST 管，物化只是
 *       没有这条行的可写值可更新，保持 SQL 原值（视为忽略）。</li>
 * </ul>
 */

import * as Y from 'yjs'
import { SERVER_SYNC_ORIGIN } from './materializer-support.js'

export const QUOTE_SHEET_META_FIELD = 'meta'
export const QUOTE_SHEET_ITEMS_FIELD = 'items'

/** `mk_quote_item.ton` / `opened_ton` 是 numeric(18,8)，这里只做「是否为有限数字」的判断。 */
export interface QuoteSheetItemValue {
  /** 报单吨位；`undefined` = 未填（SQL 里应写 NULL）。 */
  ton?: number
  /** 已开货吨位；`undefined` = 未开（SQL 里应写 NULL，<=0 归一为缺省）。 */
  openedTon?: number
  /** 行备注；`undefined` = 空（SQL 里应写 NULL）。 */
  remark?: string
}

export interface QuoteSheetMeta {
  sheetId: string | null
  version: number | null
}

export interface QuoteSheetItemPresence {
  ton: boolean
  openedTon: boolean
  remark: boolean
}

export interface QuoteSheetSnapshot {
  meta: QuoteSheetMeta
  /** key = itemId；value 只含存在的有效字段。 */
  items: Map<string, QuoteSheetItemValue>
  /** key = itemId；标记 Y.Map 中显式出现过的字段键（区分「未播种缺键」与「显式设 null/空串」）。 */
  presentFields?: Map<string, QuoteSheetItemPresence>
}

/** SQL 侧的当前值（物化基线）。 */
export interface QuoteSheetItemRecord {
  ton: number | null
  openedTon: number | null
  remark: string | null
}

/** 增量同步 SQL 权威值到 Y.Doc 的补丁。 */
export interface QuoteSheetDocPatch {
  /** 按字段更新：`null` 表示删键（清空），`undefined` 表示保持该字段不动。 */
  upsert?: ReadonlyMap<
    string,
    { ton?: number | null; openedTon?: number | null; remark?: string | null }
  >
  /** 从文档移除已被 REST 删除的行。 */
  remove?: readonly string[]
}

const MAX_REMARK_LENGTH = 255

function toFiniteNumber(value: unknown): number | undefined {
  return typeof value === 'number' && Number.isFinite(value) ? value : undefined
}

function toPositiveNumber(value: unknown): number | undefined {
  return typeof value === 'number' && Number.isFinite(value) && value > 0
    ? value
    : undefined
}

function toNonEmptyText(value: unknown): string | undefined {
  return typeof value === 'string' && value !== '' ? value : undefined
}

/** 文档值 → SQL 值：缺字段即 NULL（已开吨位 <=0 同样归一为 NULL）。 */
export function toQuoteItemRecord(
  value: QuoteSheetItemValue | undefined,
): QuoteSheetItemRecord {
  return {
    ton: value?.ton ?? null,
    openedTon: toPositiveNumber(value?.openedTon) ?? null,
    remark: value?.remark ?? null,
  }
}

/** SQL 值 → 文档值：NULL 即不写该字段（前端读出来就是"清空"）。 */
export function toQuoteItemValue(
  record: QuoteSheetItemRecord,
): QuoteSheetItemValue {
  const value: QuoteSheetItemValue = {}
  if (record.ton !== null && Number.isFinite(record.ton)) {
    value.ton = record.ton
  }
  const openedTon = toPositiveNumber(record.openedTon)
  if (openedTon !== undefined) {
    value.openedTon = openedTon
  }
  if (record.remark !== null && record.remark !== '') {
    value.remark =
      record.remark.length > MAX_REMARK_LENGTH
        ? record.remark.slice(0, MAX_REMARK_LENGTH)
        : record.remark
  }
  return value
}

export function quoteItemRecordsEqual(
  left: QuoteSheetItemRecord,
  right: QuoteSheetItemRecord,
): boolean {
  return (
    left.ton === right.ton &&
    left.openedTon === right.openedTon &&
    left.remark === right.remark
  )
}

/** 从 Y.Doc 读出纯数据快照（只读、无副作用）。 */
export function readQuoteSheetSnapshot(doc: Y.Doc): QuoteSheetSnapshot {
  const metaMap = doc.getMap<unknown>(QUOTE_SHEET_META_FIELD)
  const versionRaw = metaMap.get('version')
  const sheetIdRaw = metaMap.get('sheetId')
  const itemsMap = doc.getMap<Y.Map<unknown>>(QUOTE_SHEET_ITEMS_FIELD)
  const items = new Map<string, QuoteSheetItemValue>()
  const presentFields = new Map<string, QuoteSheetItemPresence>()
  for (const [itemId, item] of itemsMap.entries()) {
    // itemId 必须是服务端雪花 id 的十进制字符串：脏数据（空键/非数字）直接跳过，
    // 否则物化会拿它去 UPDATE 一个不存在的行。
    if (!/^\d+$/.test(itemId)) continue
    if (!(item instanceof Y.Map)) continue
    const value: QuoteSheetItemValue = {}
    const ton = toFiniteNumber(item.get('ton'))
    if (ton !== undefined) value.ton = ton
    const openedTon = toPositiveNumber(item.get('openedTon'))
    if (openedTon !== undefined) value.openedTon = openedTon
    const remark = toNonEmptyText(item.get('remark'))
    if (remark !== undefined) value.remark = remark
    items.set(itemId, value)
    presentFields.set(itemId, {
      ton: item.has('ton'),
      openedTon: item.has('openedTon'),
      remark: item.has('remark'),
    })
  }
  return {
    meta: {
      sheetId:
        typeof sheetIdRaw === 'string' && sheetIdRaw.length > 0
          ? sheetIdRaw
          : typeof sheetIdRaw === 'number' && Number.isFinite(sheetIdRaw)
            ? String(sheetIdRaw)
            : null,
      version:
        typeof versionRaw === 'number' && Number.isFinite(versionRaw)
          ? versionRaw
          : null,
    },
    items,
    presentFields,
  }
}

/**
 * 用快照整体替换文档内容（仅用于「从 SQL 播种」与结构重建）。
 *
 * <p>播种**只写 ton/openedTon/remark**：价格列不进文档。</p>
 */
export function writeQuoteSheetSnapshot(
  doc: Y.Doc,
  snapshot: QuoteSheetSnapshot,
): void {
  doc.transact(() => {
    const metaMap = doc.getMap<unknown>(QUOTE_SHEET_META_FIELD)
    if (snapshot.meta.sheetId === null) metaMap.delete('sheetId')
    else metaMap.set('sheetId', snapshot.meta.sheetId)
    if (snapshot.meta.version === null) metaMap.delete('version')
    else metaMap.set('version', snapshot.meta.version)

    const itemsMap = doc.getMap<Y.Map<unknown>>(QUOTE_SHEET_ITEMS_FIELD)
    for (const key of [...itemsMap.keys()]) {
      itemsMap.delete(key)
    }
    for (const [itemId, value] of snapshot.items) {
      if (!/^\d+$/.test(itemId)) continue
      const item = new Y.Map<unknown>()
      if (value.ton !== undefined) item.set('ton', value.ton)
      const openedTon = toPositiveNumber(value.openedTon)
      if (openedTon !== undefined) item.set('openedTon', openedTon)
      if (value.remark !== undefined) item.set('remark', value.remark)
      itemsMap.set(itemId, item)
    }
  })
}

/**
 * 将最新数据库版本号写回 Y.Doc 的 `meta.version`（默认使用服务端 origin）。
 *
 * <p>版本号未变化或不是有限数字时不开启 Yjs 事务，避免多余广播。</p>
 */
export function writeQuoteSheetVersion(
  doc: Y.Doc,
  version: string | number,
  origin: unknown = SERVER_SYNC_ORIGIN,
): boolean {
  const numeric =
    typeof version === 'number'
      ? version
      : typeof version === 'string' && /^\d+$/.test(version.trim())
        ? Number(version.trim())
        : Number.NaN
  if (!Number.isFinite(numeric)) return false
  const metaMap = doc.getMap<unknown>(QUOTE_SHEET_META_FIELD)
  if (metaMap.get('version') === numeric) return false
  doc.transact(() => {
    metaMap.set('version', numeric)
  }, origin)
  return true
}

/**
 * 将服务端 SQL 权威值增量同步回 Y.Doc（默认使用服务端 origin）。
 *
 * <p>仅写入真正发生变化的字段；无任何实际变更时不开启 Yjs 事务。</p>
 */
export function applyQuoteSheetDocPatch(
  doc: Y.Doc,
  patch: QuoteSheetDocPatch,
  origin: unknown = SERVER_SYNC_ORIGIN,
): boolean {
  const itemsMap = doc.getMap<Y.Map<unknown>>(QUOTE_SHEET_ITEMS_FIELD)
  const removeIds = (patch.remove ?? []).filter((id) => itemsMap.has(id))
  const upsertEntries: Array<
    [
      string,
      {
        ton?: number | null
        openedTon?: number | null
        remark?: string | null
      },
    ]
  > = []

  if (patch.upsert) {
    for (const [itemId, fields] of patch.upsert) {
      if (!/^\d+$/.test(itemId)) continue
      const existing = itemsMap.get(itemId)
      const currentTon =
        existing instanceof Y.Map
          ? (toFiniteNumber(existing.get('ton')) ?? null)
          : null
      const currentOpenedTon =
        existing instanceof Y.Map
          ? (toPositiveNumber(existing.get('openedTon')) ?? null)
          : null
      const currentRemark =
        existing instanceof Y.Map
          ? (toNonEmptyText(existing.get('remark')) ?? null)
          : null
      const normalizedTon =
        fields.ton === undefined
          ? undefined
          : fields.ton !== null && Number.isFinite(fields.ton)
            ? fields.ton
            : null
      const normalizedOpenedTon =
        fields.openedTon === undefined
          ? undefined
          : (toPositiveNumber(fields.openedTon) ?? null)
      const normalizedRemark =
        fields.remark === undefined
          ? undefined
          : fields.remark !== null && fields.remark !== ''
            ? fields.remark.length > MAX_REMARK_LENGTH
              ? fields.remark.slice(0, MAX_REMARK_LENGTH)
              : fields.remark
            : null

      const needsCreate = !(existing instanceof Y.Map)
      const tonDiffers =
        normalizedTon !== undefined && currentTon !== normalizedTon
      const openedTonDiffers =
        normalizedOpenedTon !== undefined &&
        currentOpenedTon !== normalizedOpenedTon
      const remarkDiffers =
        normalizedRemark !== undefined && currentRemark !== normalizedRemark
      if (needsCreate || tonDiffers || openedTonDiffers || remarkDiffers) {
        upsertEntries.push([
          itemId,
          {
            ...(tonDiffers || (needsCreate && normalizedTon !== undefined)
              ? { ton: normalizedTon }
              : {}),
            ...(openedTonDiffers ||
            (needsCreate && normalizedOpenedTon !== undefined)
              ? { openedTon: normalizedOpenedTon }
              : {}),
            ...(remarkDiffers || (needsCreate && normalizedRemark !== undefined)
              ? { remark: normalizedRemark }
              : {}),
          },
        ])
      }
    }
  }

  if (removeIds.length === 0 && upsertEntries.length === 0) return false

  doc.transact(() => {
    for (const itemId of removeIds) {
      itemsMap.delete(itemId)
    }
    for (const [itemId, fields] of upsertEntries) {
      let item = itemsMap.get(itemId)
      if (!(item instanceof Y.Map)) {
        item = new Y.Map<unknown>()
        itemsMap.set(itemId, item)
      }
      if ('ton' in fields) {
        if (fields.ton === null || fields.ton === undefined) {
          item.delete('ton')
        } else {
          item.set('ton', fields.ton)
        }
      }
      if ('openedTon' in fields) {
        if (fields.openedTon === null || fields.openedTon === undefined) {
          item.delete('openedTon')
        } else {
          item.set('openedTon', fields.openedTon)
        }
      }
      if ('remark' in fields) {
        if (fields.remark === null || fields.remark === undefined) {
          item.delete('remark')
        } else {
          item.set('remark', fields.remark)
        }
      }
    }
  }, origin)
  return true
}
