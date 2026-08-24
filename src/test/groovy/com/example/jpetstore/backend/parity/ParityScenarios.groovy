package com.example.jpetstore.backend.parity

/**
 * L2パリティのシナリオ台帳（#48 AC5・#49 AC1〜AC5・design.md §2）。
 *
 * <p>シナリオは抽象識別子で記述し、両側（{@code capture/LegacyScenarioRunner}・
 * {@code verify/NewScenarioRunner}）がそれぞれの実体へ写像する。
 *
 * <p>#49で読み取り系6本（R1〜R6）と状態変更系2本（W2/W3）を追加した（横展開＝台帳への行追加のみ・
 * canonicalモデル/コンパレータ/golden スキーマ/gradleタスクは無変更）。
 * R2（カテゴリ配下の商品一覧）・R5（検索）・R6（検索・ワイルドカード文字）はいずれも複数の内部手順
 * （複数カテゴリ・複数キーワード）を1本のシナリオに畳み込み、結果は{@code entries}に discriminator
 * （{@code categoryId}/{@code query}）付きで格納する（golden本数を8本に抑えるための設計）。
 */
class ParityScenarios {

    /** {@code EQUIVALENT}（旧同値） */
    static final String EQUIVALENT = "EQUIVALENT"

    static class Scenario {
        final String id
        final String expectation
        final List<String> divergentFields

        Scenario(String id, String expectation, List<String> divergentFields = []) {
            this.id = id
            this.expectation = expectation
            this.divergentFields = divergentFields.asImmutable()
        }

        /** {@code INTENDED_DIVERGENCE(ID-x)} 宣言かどうか。 */
        boolean isIntendedDivergence() {
            return expectation != EQUIVALENT
        }
    }

    static final List<Scenario> ALL = [
            new Scenario("order-single-item", EQUIVALENT),
            // #49 読み取り系（AC1/AC2/AC3）
            new Scenario("categories", EQUIVALENT),
            new Scenario("products-by-category", EQUIVALENT),
            new Scenario("items-by-product", EQUIVALENT),
            new Scenario("item-detail", EQUIVALENT),
            new Scenario("search-basic", EQUIVALENT),
            new Scenario("search-wildcard", "INTENDED_DIVERGENCE(ID-29)", ["entries"]),
            // #49 状態変更系（AC4/AC5）
            new Scenario("order-multi-item", EQUIVALENT),
            // #51 アカウント系（AC1/AC2・SM-1で3ケースに訂正）
            new Scenario("account-register", EQUIVALENT), // W4
            new Scenario("account-edit-nopw", EQUIVALENT), // W5a
            new Scenario("account-edit-pw", EQUIVALENT), // W5b
            new Scenario("account-edit-pwfield-absent", EQUIVALENT), // W5c
            // #51 注文履歴照会（AC3）
            new Scenario("orders-list", EQUIVALENT), // R7
            // R8a: Issueスコープ表はEQUIVALENTだが、Q6でINTENDED_DIVERGENCE(ID-24)へ意図的に変更した
            // (旧はLineItem.itemが埋まらずproductNameが空になる。値として比較可能なため正規化除外ではなく
            // 観測点として宣言する。DEVQ6詳細はmemory/dev/short_term.md参照)。
            new Scenario("order-detail-own", "INTENDED_DIVERGENCE(ID-24)",
                    ["lines[EST-1].productName"]), // R8a
            // R8b: 旧はViewOrderActionのgetOrder()未nullチェックによりNPE->500+スタックトレース露出。
            // 新はOrderApplicationService#getOrderが不存在/非所有を同一のAccessDeniedExceptionにし
            // GlobalExceptionHandlerが403へ正規化する(Q1: 404ではなく403。ID-14の趣旨=露出なしは403でも成立)。
            new Scenario("order-detail-missing", "INTENDED_DIVERGENCE(ID-14)",
                    ["httpStatus", "stackTraceExposed"]), // R8b
            // #51 カート境界値（AC4・優先度は最後）
            new Scenario("cart-boundary", EQUIVALENT),
            // #55 AC1: 台帳ID-14の観測点を1本足す(viewItem.do不正itemId->NPE->500+trace露出 / 新は404正規化)。
            // 新側は既にCatalogControllerSpec:154で404を固定済み(SqlMapItemDao.getItem:39のitem==null側を
            // 副次的に踏む=到達可能分岐1/3本目・AC-neg1により判断根拠にはしない)。読み取り専用でDBを
            // 変更しないため採取順に依存しない。
            new Scenario("item-detail-missing", "INTENDED_DIVERGENCE(ID-14)",
                    ["httpStatus", "stackTraceExposed"]),
            // #55 判断1: 台帳ID-14 as-is 3経路->4経路への訂正の4経路目。addItemToCart.doへ不正itemIdを渡すと
            // isItemInStock(i!=null false側)->getItem(null)->Cart.addItem内item.getItemId()でNPE->500+trace。
            // 新はPOST /api/cart/itemsが404に正規化する(CartControllerSpec:171で既に固定済み)。旧はNPEが
            // itemMap.get(item.getItemId())到達前に発生するためカートへ何も追加されず、DBを変更しない
            // (Cart.java:36参照)ため採取順に依存しない。
            new Scenario("cart-add-missing-item", "INTENDED_DIVERGENCE(ID-14)",
                    ["httpStatus", "stackTraceExposed"]),
            // #55 AC2: 台帳ID-18の観測点(在庫切れでもカート追加可->追加不可・上限=在庫数)。
            // 前処理でitemId=EST-3(既存シナリオが触らない・新側seedでもstock=0)の在庫を強制する。
            // 論点A: 採取順は cart-boundary の後・W3(order-insufficient-stock)の直前に固定し、旧側も
            // 前処理直前の値へ復元する(W3の「末尾・後始末なし」設計を壊さない・詳細は
            // LegacyScenarioRunner#itemOutOfStockAddのjavadoc参照)。SqlMapItemDao.isItemInStock:30の
            // i.intValue()>0 false側を踏む(到達可能分岐2/3本目)。
            new Scenario("item-out-of-stock-add", "INTENDED_DIVERGENCE(ID-18)",
                    ["outcome", "httpStatus", "entries"]),
            // 旧は成功し在庫デルタ/注文件数/合計/明細を持つが、新は失敗しこれらがすべて空になるため、
            // outcome/inventoryDeltaだけでなく成功時専用フィールド全てが宣言外の差分として扱われて
            // しまわないよう明示的に列挙する(Q4: 宣言と実測の完全一致が要求されるため)。
            new Scenario("order-insufficient-stock", "INTENDED_DIVERGENCE(ID-1)",
                    ["outcome", "inventoryDelta[EST-1]", "ordersCreated", "orderTotal",
                     "lines[EST-1].quantity", "lines[EST-1].unitPrice"]),
    ].asImmutable()

    static Scenario byId(String id) {
        Scenario found = ALL.find { it.id == id }
        if (found == null) {
            throw new IllegalArgumentException("未登録のシナリオID: ${id}")
        }
        return found
    }
}
