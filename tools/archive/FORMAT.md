# 保管庫の保存形式（version 1）

場所: ワールドフォルダ/oekaki_archive/<持ち主のUUID>.dat（1人1ファイル）。gzip 圧縮の NBT（`NbtIo.writeCompressed`）。
書き込みは `<UUID>.dat.tmp` に書いてから置き換える（途中で止まっても元のファイルが残る）。

```
{
  version: 1,
  owner: "xxxxxxxx-xxxx-...",   # 持ち主の UUID（文字列）
  name: "Steve",                # 最後に記録した時の名前（オフラインの人も名前で引ける）
  next: 7,                      # 次に振る連番 id（削除しても戻らない）
  items: [
    { id: 1, at: 1796700000000L, item: <ItemStack.CODEC を registryAccess の NbtOps で符号化したもの> },
    ...
  ]
}
```

- id は持ち主ごとの連番（1 から）。`at` は記録した時刻（エポックミリ秒）。1人あたり最大 5000 件（超えたら古いものから消える）。
- 一覧は新しい順。1 ページ 24 件。
- 読めない項目（Mod を外した等で ItemStack に戻せない）は一覧に出さないが、`items` にそのまま残して書き戻す。
- 壊れたファイルは `<UUID>.dat.broken-<時刻>` に改名して空から始める（サーバーは落ちない）。

## 流れ
記録: `JudgeService` → `ItemArchive.record(owner, stack)`（コピーを追加して即保存）
→ 再起動: `ArchiveMod` の SERVER_STARTED で `ItemArchive.load` が全ファイルを読む
→ 一覧: `/oekaki item list [名前]` または `ArchiveAction.OPEN` → `ArchivePage`（新しい順・24件・見る人用のダイヤ数つき）
→ 取り出し: `ArchiveAction.TAKE` → サーバーでダイヤを数え直して消費（D1 C2 B4 A8 S16、クリエ相当は 0）→ コピーを渡す → 一覧を送り直す
→ 削除: `ArchiveAction.DELETE` → 持ち主本人か OP だけ（サーバーで検証）。クライアントの「もう一度押す」確認は見た目だけ
サーバー停止時（SERVER_STOPPING / STOPPED）にも全員分を保存。操作は 4 tick に 1 回まで。
