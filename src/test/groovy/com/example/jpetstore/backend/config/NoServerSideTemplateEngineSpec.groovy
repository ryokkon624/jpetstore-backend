package com.example.jpetstore.backend.config

import org.springframework.context.annotation.ClassPathScanningCandidateComponentProvider
import org.springframework.core.type.filter.AnnotationTypeFilter
import org.springframework.stereotype.Controller
import org.springframework.web.bind.annotation.RestController
import spock.lang.Specification

import java.nio.file.Files
import java.nio.file.Path
import java.nio.file.Paths

/**
 * ID-6（#55 AC5・判断2）: 「JSP/サーバーサイドレンダリング → Vue3 SPA + REST API」の肯定側を固定する
 * 退行検知器（#52 DEV実測: 従来のbackendテストにJSP/ViewResolver/Thymeleafを検査するものは0件で、
 * L3 S1が観測しているのは旧SSR面の消滅〔{@code .do}が全部404〕だけだった）。
 *
 * <p>⚠️ {@code ViewResolver} はSpring Bootの既定で常に存在するため（{@code
 * ContentNegotiatingViewResolver}等）assert対象にしない（判断2・R7=偽の失敗を招く）。
 */
class NoServerSideTemplateEngineSpec extends Specification {

    private static final String BASE_PACKAGE = "com.example.jpetstore.backend"

    def "ID-6: Thymeleaf/FreeMarker/JspServletのテンプレートエンジンクラスが依存にも実装にも存在しない"() {
        expect:
        classNotFound("org.thymeleaf.TemplateEngine")
        classNotFound("freemarker.template.Configuration")
        classNotFound("org.apache.jasper.servlet.JspServlet")
    }

    def "ID-6: src/main配下に.jspファイルが0件である"() {
        given:
        Path mainDir = mainSourceDir()

        expect:
        Files.walk(mainDir).withCloseable { stream ->
            stream.filter { it.toString().endsWith(".jsp") }.count() == 0L
        }
    }

    def "ID-6: @Controllerアノテーションのクラスは全て@RestControllerである(サーバーサイドのview返却Controllerが無い)"() {
        given: "@Controller(メタ注釈で@RestControllerも含む)を実装クラスから機械的に列挙する"
        def scanner = new ClassPathScanningCandidateComponentProvider(false)
        scanner.addIncludeFilter(new AnnotationTypeFilter(Controller))
        def candidates = scanner.findCandidateComponents(BASE_PACKAGE)

        when: "@RestControllerを持たない(=素の@Controllerのみの)クラスを抽出する"
        List<String> viewControllers = candidates.findAll { beanDef ->
            Class<?> clazz = Class.forName(beanDef.beanClassName)
            clazz.getAnnotation(RestController) == null
        }*.beanClassName

        then: "1件も存在しない(=見つかった@Controllerは全て@RestController)"
        !candidates.isEmpty() // scanner自体が機能している証拠(@RestController群を実際に検出できている)
        viewControllers.isEmpty()
    }

    private static void classNotFound(String className) {
        try {
            Class.forName(className)
            assert false: "${className} がclasspathに存在する(SBDに反する。JSP/テンプレートエンジンの再導入を検知)"
        } catch (ClassNotFoundException ignored) {
            // 期待どおり: 依存にもクラスパスにも存在しない
        }
    }

    private static Path mainSourceDir() {
        // このSpec自体のclassファイル位置から`../../src/main`を辿らず、実行ディレクトリ(プロジェクトルート)
        // 基準の相対パスで解決する(Gradleのtestタスクはprojectルートを作業ディレクトリにする)。
        return Paths.get("src", "main")
    }
}
