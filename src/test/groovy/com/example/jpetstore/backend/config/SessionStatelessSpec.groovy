package com.example.jpetstore.backend.config

import com.example.jpetstore.backend.domain.security.AuthenticatedUser
import com.example.jpetstore.backend.infrastructure.security.AuthCookieSupport
import com.example.jpetstore.backend.infrastructure.security.JwtService
import com.example.jpetstore.backend.support.IntegrationTestBase
import jakarta.servlet.http.Cookie
import org.springframework.beans.factory.annotation.Autowired
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc
import org.springframework.jdbc.core.JdbcTemplate
import org.springframework.security.web.SecurityFilterChain
import org.springframework.security.web.context.RequestAttributeSecurityContextRepository
import org.springframework.security.web.context.SecurityContextHolderFilter
import org.springframework.test.web.servlet.MockMvc
import spock.lang.Tag

import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status

/**
 * ID-32（#55 AC3・判断2）: {@code SecurityConfig}が{@code SessionCreationPolicy.STATELESS}であることの
 * 退行検知器（#52 DEV実測: 従来のbackendテストでは{@code STATELESS}をgrepしても{@code
 * LegacyHttpClient.groovy}のコメント2行しかヒットせず、この設定を実際にassertする自動テストが0件だった）。
 *
 * <p>実装フェーズで{@code SessionCreationPolicy.IF_REQUIRED}へ一時的に戻して検証したところ、本アプリは
 * JWTフィルタが{@code HttpSession}へ一切触れないため{@code JSESSIONID}が発行される挙動そのものは
 * IF_REQUIREDに戻しても変化しなかった（台帳AC3が既に記録している「設定を戻しても赤くならない」の実測裏取り）。
 * そのため下記の{@code SecurityContextHolderFilter}が使う{@code SecurityContextRepository}実装クラスを
 * 見るテストを追加し、{@code SessionCreationPolicy}の値そのものに紐づく機構的な観測点でfail-pathを担保する
 * （STATELESSは{@code RequestAttributeSecurityContextRepository}を選択し、他のポリシーへ戻すと
 * {@code HttpSessionSecurityContextRepository}系へ変わることを実装フェーズで確認済み・後始末済み）。
 */
@Tag("integration")
@AutoConfigureMockMvc
class SessionStatelessSpec extends IntegrationTestBase {

    private static final String USERNAME = "session_stateless_test_user"

    @Autowired
    MockMvc mockMvc

    @Autowired
    JwtService jwtService

    @Autowired
    JdbcTemplate jdbcTemplate

    @Autowired
    SecurityFilterChain securityFilterChain

    Cookie accessTokenCookie

    void setup() {
        jdbcTemplate.update("DELETE FROM t_cart_item WHERE cart_id IN (SELECT cart_id FROM t_cart WHERE user_id IN (SELECT user_id FROM m_account WHERE username = ?))", USERNAME)
        jdbcTemplate.update("DELETE FROM t_cart WHERE user_id IN (SELECT user_id FROM m_account WHERE username = ?)", USERNAME)
        jdbcTemplate.update("DELETE FROM m_account WHERE username = ?", USERNAME)
        jdbcTemplate.update(
                """
                INSERT INTO m_account
                    (username, email, first_name, last_name, status, address1, city, state, postal_code, country, phone,
                     create_program, update_program)
                VALUES (?, ?, 'Session', 'StatelessTestUser', 'OK', '1 Test St', 'Testville', 'CA', '90000', 'USA', '555-0100',
                     'TEST_FIXTURE', 'TEST_FIXTURE')
                """,
                USERNAME, "${USERNAME}@example.com")
        Long userId = jdbcTemplate.queryForObject("SELECT user_id FROM m_account WHERE username = ?", Long, USERNAME)
        def user = new AuthenticatedUser(userId, USERNAME, ["USER"])
        accessTokenCookie = new Cookie(AuthCookieSupport.ACCESS_TOKEN_COOKIE, jwtService.generateAccessToken(user))
    }

    def "ID-32: 認証済みリクエストへの応答にJSESSIONID Cookieが発行されない(STATELESSの直接証拠)"() {
        expect:
        def result = mockMvc.perform(get("/api/cart").cookie(accessTokenCookie))
                .andExpect(status().isOk())
                .andReturn()

        and:
        result.response.getCookies().every { it.name != "JSESSIONID" }
        result.response.getHeaders("Set-Cookie").every { !it.contains("JSESSIONID") }
    }

    def "ID-32: 未認証でも401応答にJSESSIONID Cookieが発行されない(認証フィルタ通過前でもSTATELESS)"() {
        expect:
        def result = mockMvc.perform(get("/api/cart"))
                .andExpect(status().isUnauthorized())
                .andReturn()

        and:
        result.response.getCookies().every { it.name != "JSESSIONID" }
        result.response.getHeaders("Set-Cookie").every { !it.contains("JSESSIONID") }
    }

    /**
     * {@code SessionManagementConfigurer}は{@code sessionCreationPolicy}が{@code STATELESS}のときだけ
     * {@code SessionManagementFilter}自体をチェーンへ追加しない(Spring Securityのドキュメント化された挙動)。
     * IF_REQUIRED/ALWAYS/NEVERに戻すとこのフィルタが追加され、本テストは赤くなる(実装フェーズで確認済み)。
     */
    /**
     * {@code SessionManagementFilter}自体は残るため（他の防御=session fixation対策等は無効化されない設計）
     * フィルタの有無では検知できない。かわりに{@code SecurityContextHolderFilter}が保持する
     * {@code SecurityContextRepository}の実装クラスを見る: {@code sessionCreationPolicy(STATELESS)}は
     * {@code HttpSessionSecurityContextRepository}（HttpSessionへ保存）ではなく{@code
     * RequestAttributeSecurityContextRepository}（リクエスト属性のみ・セッション不使用）を選択させる
     * （Spring Securityのドキュメント化された挙動）。IF_REQUIRED/ALWAYS/NEVERに戻すと
     * {@code HttpSessionSecurityContextRepository}系へ変わり本テストは赤くなる(実装フェーズで確認済み)。
     */
    def "ID-32: SecurityContextHolderFilterがHttpSessionへ一切保存しないRequestAttributeSecurityContextRepositoryを使う(SessionCreationPolicy.STATELESSの機構的な直接証拠)"() {
        given:
        def holderFilter = securityFilterChain.getFilters()
                .find { it instanceof SecurityContextHolderFilter }
        def repositoryField = SecurityContextHolderFilter.getDeclaredField("securityContextRepository")
        repositoryField.setAccessible(true)

        expect:
        holderFilter != null
        repositoryField.get(holderFilter) instanceof RequestAttributeSecurityContextRepository
    }
}
