# 効果 18 種の処理一覧（実装: src/item/main/java/dev/pixelforge/item/ItemEffects.java）
power = p（1..3）。「持っている間」= メイン/オフハンドに持っている MELEE/TOOL/RANGED/SHIELD/CHARM。20tick ごとに 40tick の短い効果で付け直す（外すと約2秒で切れる。暗視だけ点滅回避で 240tick 付け、外したら自分で消す）。

| 効果 | 種別 | 処理（MELEE/TOOL=近接で当てた・RANGED=弾が当たった・THROWABLE=投げて当たった・SHIELD=防いだ・CHARM=右クリック） |
|---|---|---|
| FIRE 炎 | 相手 | 相手を 2p 秒着火（igniteForSeconds）。FOOD は食べると耐火 30 秒 |
| FREEZE 氷結 | 相手 | 鈍化(p-1) 3 秒 ＋ 凍結度を満タン（凍え表示） |
| POISON 毒 | 相手 | 毒(p-1) (3+p) 秒 |
| LIGHTNING 雷 | 相手 | 命中時 10p% で落雷。持ち主ごとクールダウン 5 秒。見た目だけの雷＋周囲 3 ブロックに自前ダメージ（4+2p、持ち主は除く） |
| KNOCKBACK 衝撃 | 相手 | 持ち主から遠ざかる向きに追加ノックバック 0.5p |
| LIFESTEAL 吸血 | 持ち主 | 与えたダメージ（spec.damage、最低1）の 10p% を持ち主が回復。SHIELD は反撃ダメージ、CHARM は範囲ダメージに対して |
| HEAL 回復 | 自分 | FOOD=食べると / CHARM=右クリックで 2p ハート。THROWABLE=当てた相手が 2p ハート。MELEE/TOOL/RANGED/SHIELD=命中・射撃・防御のたびに p ハート（5 秒に 1 回） |
| SPEED 俊足 | 自分 | 移動速度(p-1)。持っている間 / FOOD 30 秒 / THROWABLE は当てた相手に 10 秒 |
| JUMP 跳躍 | 自分 | 跳躍力(p-1)。同上 |
| NIGHT_VISION 暗視 | 自分 | 暗視。同上 |
| EXPLOSION 爆発 | 命中点 | 命中点で小爆発。強さ s=0.5+0.5p、半径 2+s、ダメージ 3s（距離で減衰）。地形は壊さない（Level#explode を使わず粒子・音＋自前ダメージ）。持ち主は無傷。MELEE/TOOL=相手の位置、RANGED/THROWABLE=着弾点、SHIELD=防いだ相手の位置、CHARM=範囲内の各敵 |
| WATER_BREATHING 水中呼吸 | 自分 | 水中呼吸。同上 |
| GLOW 発光 | 相手/自分 | 当てた相手を 10 秒発光。CHARM は自分に発光（持っている間）。FOOD は自分に 30 秒 |
| LEVITATE 浮遊 | 相手/自分 | 当てた相手を p 秒浮遊(levitation)。CHARM は自分に低速落下（持っている間）。FOOD は低速落下 30 秒 |
| MINING 採掘 | 自分 | TOOL=tool 部品の採掘速度が 4+2p（効果なしなら 4）。他の種類は採掘速度上昇(p-1)。FOOD/THROWABLE も同様 |
| LUCK 幸運 | 自分 | 幸運(p-1)。同上 |
| REGEN 再生 | 自分 | 持っている間は 20tick ごとに 0.4×2^(p-1) HP を直接回復（再生効果の周期と付け直しが合わないため）。FOOD/THROWABLE は再生(p-1) |
| RESISTANCE 耐性 | 自分 | 耐性(p-1)。同上 |

## 種類ごとの部品（DrawnItemFactory.create）
| kind | 個数 | 部品 |
|---|---|---|
| MELEE | 1 | ATTRIBUTE_MODIFIERS（攻撃力=damage, 攻撃速度=attackSpeed）, WEAPON(1), MAX_DAMAGE=durability |
| TOOL | 1 | 上に加え TOOL（つるはし+斧+シャベルの採掘対象、速さ 4+2×MINING、耐久で採取できる硬さが決まる）, WEAPON(2) |
| RANGED | 1 | MAX_DAMAGE, USE_COOLDOWN（max(cooldownTicks,10)）。右クリックで雪玉系の弾（DrawnProjectile）を発射、damage を与え相手効果を乗せる。1発で耐久 -1 |
| THROWABLE | 8 | MAX_STACK_SIZE=8, USE_COOLDOWN（最低4）。右クリックで 1 個投げる（DrawnProjectile、消費 1） |
| FOOD | 4 | MAX_STACK_SIZE=4, FOOD（満腹度 4+damage/2、飽和 ×0.6、満腹でも食べられる）, CONSUMABLE（バニラ食べ物）。食べると finishUsingItem で自分効果 |
| CHARM | 1 | MAX_DAMAGE, USE_COOLDOWN（max(cooldownTicks,100)）。右クリックで周囲 4 ブロックの敵（Enemy）へ相手効果、自分に HEAL。発動 1 回で耐久 -1 |
| SHIELD | 1 | MAX_DAMAGE, BLOCKS_ATTACKS（バニラの盾と同じ防御）。防いだ瞬間（Fabric AFTER_DAMAGE の blocked）に相手効果・反撃（damage>0）|
