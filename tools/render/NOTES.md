# render 担当メモ（T6）

## 選んだ方式: (b) SpecialModelRenderer。ただしコーデックは登録せず、Fabric の modifyItemModelAfterBake で差し込む

1. `assets/oekaki/items/drawn_item.json` は普通の `minecraft:model` で、`oekaki:item/drawn_item` を指す。
   このモデルは親が `minecraft:item/handheld`（バニラ剣と同じ持ち方）で、テクスチャは「？」の紙（`textures/item/drawn_item.png`）。
2. `RenderClient` が `ModelLoadingPlugin.register` を呼び、`Context.modifyItemModelAfterBake()` に登録する。
   `itemId == oekaki:drawn_item` のとき、`new SpecialModelWrapper.Unbaked(oekaki:item/drawn_item, Optional.empty(), DrawingSpecialRenderer.Unbaked.INSTANCE).bake(ctx.bakingContext(), ctx.transformation())`
   を作り、`DrawnItemModel` で包んで返す。
3. `DrawingSpecialRenderer.extractArgument(ItemStack)` が `OekakiComponents.DRAWING` を読み、`DrawingTextures.handle(bytes)` で
   「動的テクスチャの Identifier ＋ 押し出し形状」を得る。`submit` で `SubmitNodeCollector.submitCustomGeometry(pose, RenderTypes.entityCutout(tex), …)` を使って
   表・裏（全面 1 枚ずつ、透明はカットアウト）＋不透明ピクセルの縁ごとの側面を描く（バニラ item/generated と同じ厚み 7.5/16..8.5/16）。
   エンチャントの光沢は `RenderTypes.entityGlint()` で同じ形状をもう一度。

### この方式にした理由
- `ItemModels.ID_MAPPER` も `SpecialModelRenderers.ID_MAPPER` も **private**（apidump で確認）。独自の `type` を json に書く (a) 案や、json で `minecraft:special` から独自 renderer を呼ぶ案は、Mixin/AW なしでは登録できない。
- Fabric の `modifyItemModelAfterBake` なら登録不要で、焼き上がった ItemModel を直接差し替えられる。土台モデルは drawn_item.json がすでに参照している
  `oekaki:item/drawn_item` と同じなので、依存解決（resolveDependencies）も済んでいる。
- `SpecialModelWrapper` を使うので、持ち方（display）・GUI ライト・パーティクル・extents はバニラが土台モデルから取る。インベントリ・一人称/三人称の手・地面・額縁は
  すべて `ItemModelResolver` → この ItemModel → `ItemStackRenderState` の同じ経路なので、どこでも同じ絵になる。
- 差し替えが失敗しても（例外はログして元のモデルを返す）、元の json モデル＝「？」の紙がそのまま出る。

## 壊れた絵 / 絵なし
- `DRAWING` が null・長さ 1024 以外・全部透明 → `FallbackDrawing`（「？」の紙、32x32。PNG と同じ絵を Java でも持つ）を動的テクスチャにして描く。
- 動的テクスチャが作れない（レンダースレッド外・例外）→ リソースの `oekaki:textures/item/drawn_item.png` を同じ形状で描く。
- `DrawnItemModel.update` で例外が出たら元モデルで描く。

## テクスチャのリーク対策（DrawingTextures）
- 内容（Drawing.of で正規化した 1024 バイト）の FNV-1a 64bit で `oekaki:dynamic/drawing_<16桁hex>` を作る。衝突時は中身を比べて番号をずらす。
- 同じ配列インスタンスは `WeakHashMap<byte[], Identifier>`（配列は同一性で比較される）で毎フレームのハッシュを省く。
- 使うたび `lastUsed` を更新。`ClientTickEvents.END_CLIENT_TICK` → `DrawingTextures.tick()`：10 秒ごとに 60 秒使われていないものを `TextureManager.release`。
  256 枚を超えたら、直近 1 秒に使っていないものから古い順に即解放（キャンバスのプレビューで量産されても溜まらない）。
- `ClientPlayConnectionEvents.DISCONNECT` で全部解放。
- GUI のアイテム画像キャッシュ用に、`ItemStackRenderState.appendModelIdentityElement(Handle)` を足す（Handle の equals は Identifier だけ）。

## 使った 26.2 の API（すべて /home/claude/apidump で確認）
minecraft-client:
- `net.minecraft.client.renderer.item.SpecialModelWrapper$Unbaked(Identifier, Optional<Transformation>, SpecialModelRenderer$Unbaked<?>)`, `.bake(ItemModel$BakingContext, Matrix4fc)`
- `net.minecraft.client.renderer.item.ItemModel#update(ItemStackRenderState, ItemStack, ItemModelResolver, ItemDisplayContext, ClientLevel, ItemOwner, int)`
- `net.minecraft.client.renderer.item.ItemStackRenderState#appendModelIdentityElement(Object)`
- `net.minecraft.client.renderer.special.SpecialModelRenderer<T>`: `submit(T, PoseStack, SubmitNodeCollector, int, int, boolean, int)`, `getExtents(Consumer<Vector3fc>)`, `extractArgument(ItemStack)`
- `net.minecraft.client.renderer.special.SpecialModelRenderer$Unbaked<T>`: `bake(SpecialModelRenderer$BakingContext)`, `type()`
- `net.minecraft.client.renderer.SubmitNodeCollector`（`OrderedSubmitNodeCollector#submitCustomGeometry(PoseStack, RenderType, SubmitNodeCollector$CustomGeometryRenderer)`）、`CustomGeometryRenderer#render(PoseStack$Pose, VertexConsumer)`
- `net.minecraft.client.renderer.rendertype.RenderTypes#entityCutout(Identifier)`, `#entityGlint()`
- `com.mojang.blaze3d.vertex.VertexConsumer#addVertex(PoseStack$Pose, float, float, float)`, `setColor(int)`, `setUv(float, float)`, `setOverlay(int)`, `setLight(int)`, `setNormal(PoseStack$Pose, float, float, float)`
- `com.mojang.blaze3d.platform.NativeImage(int, int, boolean)`, `#setPixel(int, int, int)`（ARGB）, `#close()`
- `net.minecraft.client.renderer.texture.DynamicTexture(Supplier<String>, NativeImage)`, `#upload()`
- `net.minecraft.client.renderer.texture.TextureManager#register(Identifier, AbstractTexture)`, `#release(Identifier)`
- `net.minecraft.client.Minecraft#getInstance()`, `#getTextureManager()`
- `com.mojang.blaze3d.systems.RenderSystem#isOnRenderThread()`
minecraft:
- `net.minecraft.resources.Identifier#fromNamespaceAndPath`, `#getPath`、`net.minecraft.world.item.ItemStack#get(DataComponentType)`
fabric:
- `net.fabricmc.fabric.api.client.model.loading.v1.ModelLoadingPlugin#register`, `ModelLoadingPlugin$Context#modifyItemModelAfterBake()`
- `ModelModifier$AfterBakeItem#modifyModelAfterBake(ItemModel, ModelModifier$AfterBakeItem$Context)`、Context の `itemId()`, `bakingContext()`, `transformation()`
- `net.fabricmc.fabric.api.client.event.lifecycle.v1.ClientTickEvents#END_CLIENT_TICK`
- `net.fabricmc.fabric.api.client.networking.v1.ClientPlayConnectionEvents#DISCONNECT`
apidump に無いもの（DFU/ライブラリ）:
- `com.mojang.serialization.MapCodec.unit(A)`（DFU。バニラの EmptyModel 等が同じ書き方。type() は直列化されないので実際には呼ばれない）
- `org.slf4j.LoggerFactory`、`org.joml.Vector3f`

## 確かめたこと（ここで）
- `FallbackDrawing` / `DrawnGeometry` は MC 非依存。javac で単体テスト: 1 ピクセルの絵で 6 面、全四角形の巻き順と法線が一致、Java の「？」と PNG の絵が一致。
- 他はビルドできないので CI 待ち。

## 不確かな点
- `RenderTypes.entityCutout` は両面描画（カリング無し）。裏面の四角形もあるので見た目は問題ないはずだが、`itemCutout` の方がバニラのアイテムに近い光り方かもしれない（頂点形式が未確認のため entityCutout を選んだ）。
- 壊すときのパーティクルは土台モデル（「？」の紙）のテクスチャになる。
- `SpecialModelWrapper.update` が引数を identity に足すかはバイトコード本体が見えないため不明 → `DrawnItemModel` で必ず足している（重複しても害なし）。

## CI の三人称（前から）で「何も持っていない」ように見えた件（調査結果）
- 0007 のスクショを拡大すると、右手の位置に赤い細い線（数ピクセル）がちゃんと描かれている。描画は出ていて、正面から見るとほとんど見えないだけ。
- 理由: 持ち方は親 `minecraft:item/handheld` の thirdperson_righthand（rotation [0,-90,55]）。Y 軸で -90° 回るので、アイテムの面がプレイヤーの前後方向の縦の面になり、正面のカメラからは縁しか見えない（バニラの剣・棒も前からは細い線に見える）。
  テストの絵（火のナイフ）は細い斜めの線なので、ほぼ見えなくなる。
- 一人称（0006）・地面（0008）・ホットバーで同じ絵が出ているので、ItemDisplayContext ごとの分岐・submit 経路・変換行列に問題は無い（コードは全コンテキストで同じ経路で、display 以外の分岐は無い）。
- 確かめ方: 三人称は横（またはななめ後ろ）から撮るか、塗りの多い絵にする。比べるならバニラの剣を反対の手に持たせて同じ角度で撮る。

## 契約 v2（色無制限モード）対応
- `DrawingSpecialRenderer.extractArgument`: `OekakiComponents.DRAWING_RGB` があって使える（長さ 1024・不透明 1 つ以上）ならそれ、無ければ従来の `DRAWING`。
- `DrawingTextures.get(int[] argb)` / `handleArgb(int[])` を追加。アルファ 128 以上→255、未満→0 に丸めて（`Drawing.fromArgb` と同じ基準）テクスチャにする。
  キーは `oekaki:dynamic/drawing_rgb_<hash>`、染料版は `drawing_<hash>` なので衝突しない。内部は両方とも正規化した ARGB で持ち、ハッシュ（FNV-1a 64bit）と衝突確認もそれで行う。
- 押し出しの縁は `DrawnGeometry.buildArgb`（同じアルファ基準）で判定する。染料版も内部では ARGB に直してから同じ処理を通す。

## 契約 v4（防具モード）: 着た姿
- 方式: `EquipmentLayerRenderer#renderLayers(LayerType, ResourceKey<EquipmentAsset>, Model, Object, ItemStack, PoseStack, SubmitNodeCollector, int light, Identifier playerTexture, int outlineColor, int order)` の HEAD に `@Inject(cancellable)`（`EquipmentLayerRendererMixin`、oekaki.render.client.mixins.json に登録）。
  asset が `oekaki:drawn_armor`（`ResourceKey#identifier()` で比較）かつ層が `HUMANOID` / `HUMANOID_LEGGINGS` のとき、`DrawnArmorRenderer.render` が
  `collector.order(order).submitModel(model, state, pose, RenderTypes.armorCutoutNoCull(動的テクスチャ), light, OverlayTexture.NO_OVERLAY, -1, null, outlineColor, null)`、
  光沢は `RenderTypes.armorEntityGlint()` で同じ模型をもう一度描いてから cancel する。模型（humanoid か leggings か）は HumanoidArmorLayer が部位で選んで渡してくるので、そのまま使う。
- `DrawingTextures.get(ArmorSkin) -> Identifier`: 128x64 の動的テクスチャ（`oekaki:dynamic/armor_<部位>_<hash>`）。キャッシュ・解放はアイテムの絵と同じ仕組み。何も塗っていない・失敗したときは null → 何も描かない（透明）。
  バニラ防具テクスチャ（64x32）のちょうど 2 倍なので、模型の UV（割合）はそのまま合う。
- `assets/oekaki/equipment/drawn_armor.json`（humanoid / humanoid_leggings の層、texture `oekaki:drawn_armor`）と、透明な 128x64 の
  `textures/entity/equipment/{humanoid,humanoid_leggings}/drawn_armor.png`（Mixin が効かないときに紫黒の欠けテクスチャを出さないための保険。gen_textures.py で生成）。
- 子ども用の層（HUMANOID_BABY）は UV が違うので描かない（asset に層が無いのでバニラ処理でも何も出ない）。
- 持ち物・手の見た目は、item 担当が入れる DRAWING_RGB（=skin.icon()）を既存の描画がそのまま使う。
- 使った API（apidump で確認）: `EquipmentLayerRenderer#renderLayers`（11 引数版）、`EquipmentClientInfo$LayerType.HUMANOID / HUMANOID_LEGGINGS`、`ResourceKey#identifier()`、
  `OrderedSubmitNodeCollector#submitModel(Model, Object, PoseStack, RenderType, int, int, int, TextureAtlasSprite, int, ModelFeatureRenderer$CrumblingOverlay)`、`SubmitNodeCollector#order(int)`、
  `RenderTypes#armorCutoutNoCull(Identifier)`, `#armorEntityGlint()`、`OverlayTexture.NO_OVERLAY`、`ItemStack#hasFoil()`。
- 不確か: 本体のバイトコードが見えないので、(1) 9 引数版が 11 引数版に委ねていること、(2) 11 引数版の int の並びが (light, …, outlineColor, order) であることは推測（バニラ 1.21.9 系の実装と同じと仮定）。
  (1) が違うと着た姿が透明になる（落ちない）。

## 契約 v6: 手に持った時の調整（HeldPose）
- `DrawnItemModel` は ItemDisplayContext が FIRST_PERSON_{LEFT,RIGHT}_HAND / THIRD_PERSON_{LEFT,RIGHT}_HAND のときだけ、手用の SpecialModelWrapper（`DrawingSpecialRenderer.HAND`）を使う。
  それ以外（GUI・GROUND・FIXED・HEAD・ON_SHELF）は従来どおり（HeldPose を掛けない）。土台モデルと display は同じ。
- `DrawingSpecialRenderer.HAND.extractArgument` が `OekakiComponents.HELD_POSE` を読み、`Arg(handle, pose)` を返す（既定・無しなら pose=null）。
  `submit` で pushPose → `applyHeldPose`（絵の中心 (0.5,0.5,0.5) 基準に 反転→回転→拡大→移動。回転は表から見て時計回りが正なので `Axis.ZP.rotationDegrees(-rot)`、dx/dy は /16）→ 描画 → popPose。
- 左手: 絵の平面（モデル空間）で掛けているので、handheld の左手の持ち方（右手の左右対称）で見た目が自然に鏡像になる。特別な処理はしない。
- GUI の同一性には Arg（テクスチャと pose）を足す。
- 使った API: `ItemDisplayContext` の各値、`PoseStack#pushPose/popPose/translate(float,float,float)/scale/mulPose(Quaternionfc)`、`com.mojang.math.Axis.ZP`、`Axis#rotationDegrees(float)`。
- core の `HeldPreview`: バニラの一人称の手の変換を、腕の位置 (0.56,-0.52,-0.72)、firstperson_righthand（[1.13,3.2,1.13]/16・XYZ[0,-90,25]・0.68）、FOV 70° の透視の順にそのまま追った簡易描画。
  見本は tools/render/held_preview.png（HeldDemo.java + held_compose.py）。既定の位置と角度は CI の一人称スクショ 0006 とほぼ同じ（画面右下から右上の端へ抜ける）。
  キャンバスでは実機に近い横長（16:9 前後）で使うと見た目が合う。
- 修正（canvas の 96x96 の枠に何も映らなかった件）: HeldPreview の画角を「一人称の右下の手元を切り取ったもの」に変えた。既定の持ち方の絵の四隅と拳を囲む四角（透視投影した面の座標）を
  1.45 倍に広げ、出力の短い辺に合わせて枠の (0.62, 0.55) の位置に置く。縦横比に関係なく同じ見え方になる。腕は握る位置から枠の右下の外へ伸びる帯として画面上で描く。
  向き・回転方向・遠近は実機の一人称のまま。見本は 96x96 と 160x90 の 2 段（held_preview.png）。
- HeldPose の dz（契約変更）: `applyHeldPose` の平行移動を (dx, dy, dz)/16 にした（dz は絵の面に垂直、表 +Z 側が正）。手の 4 コンテキストだけに掛かるのは従来どおり。core の HeldPreview（簡易図）は dz をまだ反映していない（プレビューにはもう使っていない）。
