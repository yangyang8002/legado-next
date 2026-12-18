package io.legado.app.help.webView

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import org.mozilla.javascript.Context
import org.mozilla.javascript.ContextFactory
import org.mozilla.javascript.Scriptable

/**
 * 纯 JVM 测试：不需要 Android WebView。
 * - 静态扫描 ES6+ 语法，Rhino 1.8 语言级别编译检查结构；
 * - Rhino 中执行桥接脚本（Rhino 没有原生 Promise，会走 ES5 fallback 分支），验证随机接口名
 *   捕获/删除、Promise 链、参数转换、失败拒绝与结果回调清理。
 */
class WebViewBridgeScriptsTest {

    private fun injectionScript() = WebViewBridgeScripts.injectionScript(JAVA, SOURCE, CACHE, RESULT)

    private fun runOnlyInjectionScript() =
        WebViewBridgeScripts.runOnlyInjectionScript(JAVA, CACHE, RESULT)

    private fun renderedScripts(): Map<String, String> = mapOf(
        "injection" to injectionScript(),
        "injection2" to runOnlyInjectionScript(),
        "basic" to WebViewBridgeScripts.basicScript(BASIC),
        "theme-dark" to WebViewBridgeScripts.themeChangeScript(true),
        "theme-light" to WebViewBridgeScripts.themeChangeScript(false),
        "selection" to WebViewBridgeScripts.selectionChangeScript("TextSelectionBridge"),
        "preload" to WebViewBridgeScripts.preloadScript(injectionScript(), "java.log('preload');"),
    )

    @Test
    fun renderedScriptsContainNoNonEs5Syntax() {
        renderedScripts().forEach { (name, script) ->
            val violations = Es5SyntaxCheck.violations(script)
            assertTrue("$name 仍含非 ES5 语法: $violations", violations.isEmpty())
        }
    }

    @Test
    fun renderedScriptsCompileWithRhinoInJs18LanguageMode() {
        renderedScripts().forEach { (name, script) ->
            val cx = ContextFactory().enterContext()
            try {
                cx.languageVersion = Context.VERSION_1_8
                cx.optimizationLevel = -1
                cx.compileString(script, name, 1, null)
            } finally {
                Context.exit()
            }
        }
    }

    @Test
    fun es5ScannerFlagsKnownNonEs5Syntax() {
        assertTrue(Es5SyntaxCheck.violations("var f = () => 1;").isNotEmpty())
        assertTrue(Es5SyntaxCheck.violations("var x = y?.z;").isNotEmpty())
        assertTrue(Es5SyntaxCheck.violations("var x = y ?? 1;").isNotEmpty())
        assertTrue(Es5SyntaxCheck.violations("const x = 1;").isNotEmpty())
        assertTrue(Es5SyntaxCheck.violations("function f(...args) {}").isNotEmpty())
        assertTrue(Es5SyntaxCheck.violations("var s = `a`;").isNotEmpty())
        // 字符串字面量里的 "=>" / "const" 不能误报
        assertTrue(Es5SyntaxCheck.violations("var s = 'a => b const ?.';").isEmpty())
    }

    @Test
    fun injectionScriptCapturesAndDeletesRandomBridgeNames() {
        val script = injectionScript()
        listOf(JAVA, SOURCE, CACHE).forEach { name ->
            assertTrue(script.contains("window.$name"))
            assertTrue(script.contains("delete window.$name"))
        }
        assertTrue(script.contains("window.$RESULT = function(id, success)"))
        assertFalse("source 不应在仅 run 脚本中被读取", runOnlyInjectionScript().contains(SOURCE))
        assertTrue(runOnlyInjectionScript().contains("delete window.$JAVA"))
        assertTrue(runOnlyInjectionScript().contains("delete window.$CACHE"))
        assertFalse(runOnlyInjectionScript().contains("ajaxAwait"))

        ALL_BRIDGE_FUNCTIONS.forEach { funName ->
            assertTrue("缺少桥函数 $funName", script.contains("function $funName("))
        }
    }

    @Test
    fun injectionAssignmentsMatchesLegacyScript() {
        assertEquals(
            "try{var cache=$CACHE,source=$SOURCE,java=$JAVA;}catch(e){}",
            WebViewBridgeScripts.injectionAssignments(CACHE, SOURCE, JAVA),
        )
    }

    @Test
    fun preloadScriptWrapsWithEs5FunctionIife() {
        assertEquals(
            "(function() {\nvar a = 1;\njava.log('x');\n})();",
            WebViewBridgeScripts.preloadScript("var a = 1;", "java.log('x');"),
        )
        assertEquals(
            "(function() {\nvar a = 1;\n\n})();",
            WebViewBridgeScripts.preloadScript("var a = 1;", null),
        )
        assertFalse(WebViewBridgeScripts.preloadScript("var a = 1;", null).contains("=>"))
    }

    @Test
    fun resultCallbackScriptEscapesRequestId() {
        val trickyId = "req_'quote'\\slash\nnewline"
        inRhino { cx, scope ->
            cx.evaluateString(scope, "var capturedId = null; var capturedOk = null;", "setup", 1, null)
            cx.evaluateString(
                scope,
                "var window = { rq: function(id, ok) { capturedId = id; capturedOk = ok; } };",
                "setup",
                1,
                null,
            )
            cx.evaluateString(
                scope,
                WebViewBridgeScripts.resultCallbackScript("rq", trickyId, true),
                "callback",
                1,
                null,
            )
            assertEquals(trickyId, evalString(cx, scope, "capturedId"))
            assertTrue(evalBoolean(cx, scope, "capturedOk === true"))
        }
    }

    @Test
    fun injectionBridgeResolvesRejectsAndCleansUpCallbacks() {
        inRhino { cx, scope ->
            evictNativePromise(cx, scope)
            cx.evaluateString(scope, injectionScopeScript(deferCallbacks = false), "setup", 1, null)
            cx.evaluateString(scope, injectionScript(), "injection", 1, null)

            assertTrue(evalBoolean(cx, scope, "typeof window.$JAVA === 'undefined'"))
            assertTrue(evalBoolean(cx, scope, "typeof window.$SOURCE === 'undefined'"))
            assertTrue(evalBoolean(cx, scope, "typeof window.$CACHE === 'undefined'"))
            assertTrue(evalBoolean(cx, scope, "typeof window.$RESULT === 'function'"))
            // preloadJs 依赖的局部名字必须保留
            assertTrue(
                evalBoolean(
                    cx,
                    scope,
                    "typeof java === 'object' && typeof source === 'object' && typeof cache === 'object'",
                )
            )
            assertEquals("source-key", evalString(cx, scope, "source.getKey()"))

            cx.evaluateString(
                scope,
                "var answer = null; run('1+1').then(function(v) { answer = v; });",
                "run",
                1,
                null,
            )
            assertEquals("value:run:1+1", evalString(cx, scope, "answer"))
            assertEquals("run", evalString(cx, scope, "calls[0].funName"))
            assertEquals("1+1", evalString(cx, scope, "calls[0].args[0]"))
            assertTrue(evalBoolean(cx, scope, "String(calls[0].id).indexOf('req_run_') === 0"))
            assertEquals(0, pendingCallbackCount(cx, scope))

            cx.evaluateString(
                scope,
                """
                    var variadic = null;
                    ajaxAwait('http://x', null, { toString: function() { return 'h'; } }, 42)
                        .then(function(v) { variadic = v; });
                """.trimIndent(),
                "ajax",
                1,
                null,
            )
            assertEquals("value:ajaxAwait:http://x||h|42", evalString(cx, scope, "variadic"))
            assertEquals(4, evalInt(cx, scope, "calls[1].args.length"))
            assertTrue(evalBoolean(cx, scope, "calls[1].args[1] === null"))
            assertEquals("h", evalString(cx, scope, "calls[1].args[2]"))
            assertEquals("42", evalString(cx, scope, "calls[1].args[3]"))

            cx.evaluateString(
                scope,
                "var downloaded = null; downloadFileAwait('http://x/a.jpg').then(function(v) { downloaded = v; });",
                "download",
                1,
                null,
            )
            assertEquals("value:downloadFileAwait:http://x/a.jpg", evalString(cx, scope, "downloaded"))
            assertEquals("downloadFileAwait", evalString(cx, scope, "calls[2].funName"))
            assertEquals(0, pendingCallbackCount(cx, scope))

            cx.evaluateString(
                scope,
                """
                    var failValue = null;
                    shouldFail = true;
                    run('boom').then(function() { failValue = 'resolved'; }, function(e) { failValue = e; });
                """.trimIndent(),
                "fail",
                1,
                null,
            )
            assertEquals("error:run", evalString(cx, scope, "failValue"))
            assertEquals(0, pendingCallbackCount(cx, scope))
        }
    }

    @Test
    fun injectionBridgeResolvesAfterDeferredResultCallback() {
        inRhino { cx, scope ->
            evictNativePromise(cx, scope)
            cx.evaluateString(scope, injectionScopeScript(deferCallbacks = true), "setup", 1, null)
            cx.evaluateString(scope, injectionScript(), "injection", 1, null)

            cx.evaluateString(
                scope,
                "var deferred = null; run('deferred').then(function(v) { deferred = v; });",
                "run",
                1,
                null,
            )
            assertEquals(1, pendingCallbackCount(cx, scope))
            assertTrue(evalBoolean(cx, scope, "deferred === null"))
            cx.evaluateString(scope, "window.$RESULT(calls[0].id, true);", "resolve", 1, null)
            assertEquals("value:run:deferred", evalString(cx, scope, "deferred"))
            assertEquals(0, pendingCallbackCount(cx, scope))
        }
    }

    @Test
    fun injectionBridgeRejectsCleanlyWhenJavaBridgeIsMissing() {
        inRhino { cx, scope ->
            evictNativePromise(cx, scope)
            cx.evaluateString(scope, injectionScopeScript(deferCallbacks = false), "setup", 1, null)
            // 模拟 JS 接口尚未注入或注入失败：window 上没有 java 对象。
            cx.evaluateString(scope, "delete window.$JAVA;", "setup", 1, null)
            cx.evaluateString(scope, injectionScript(), "injection", 1, null)

            cx.evaluateString(
                scope,
                """
                    var missing = null;
                    run('x').then(function() { missing = 'resolved'; }, function(e) {
                        missing = String(e && e.message ? e.message : e);
                    });
                """.trimIndent(),
                "run",
                1,
                null,
            )
            assertTrue(
                evalString(cx, scope, "missing").contains("JS bridge is unavailable"),
            )
            assertEquals(0, pendingCallbackCount(cx, scope))
        }
    }

    @Test
    fun basicScriptPolyfillsOrientationAndCloseWithGracefulFallback() {
        inRhino { cx, scope ->
            evictNativePromise(cx, scope)
            cx.evaluateString(
                scope,
                """
                    var lockCalls = [];
                    var closeCount = 0;
                    var lockDone = false;
                    var window = {
                        screen: { orientation: {} },
                        $BASIC: {
                            lockOrientation: function(o) { lockCalls.push(o); },
                            onCloseRequested: function() { closeCount++; }
                        }
                    };
                """.trimIndent(),
                "setup",
                1,
                null,
            )
            cx.evaluateString(scope, WebViewBridgeScripts.basicScript(BASIC), "basic", 1, null)
            assertTrue(evalBoolean(cx, scope, "typeof window.screen.orientation.lock === 'function'"))
            assertTrue(evalBoolean(cx, scope, "typeof window.screen.orientation.unlock === 'function'"))

            cx.evaluateString(
                scope,
                "window.screen.orientation.lock('landscape').then(function() { lockDone = true; });",
                "lock",
                1,
                null,
            )
            assertEquals("landscape", evalString(cx, scope, "lockCalls[0]"))
            assertTrue(evalBoolean(cx, scope, "lockDone === true"))
            cx.evaluateString(scope, "window.screen.orientation.unlock();", "unlock", 1, null)
            assertEquals("unlock", evalString(cx, scope, "lockCalls[1]"))
            cx.evaluateString(scope, "window.close();", "close", 1, null)
            assertEquals(1, evalInt(cx, scope, "closeCount"))
        }
    }

    @Test
    fun basicScriptStillOverridesCloseWithoutOrientationOrBridge() {
        inRhino { cx, scope ->
            evictNativePromise(cx, scope)
            cx.evaluateString(scope, "var window = {};", "setup", 1, null)
            cx.evaluateString(scope, WebViewBridgeScripts.basicScript(BASIC), "basic", 1, null)
            assertTrue(evalBoolean(cx, scope, "typeof window.close === 'function'"))
            // 没有 bridge 时 close 不应抛错
            cx.evaluateString(scope, "window.close();", "close", 1, null)

            // 有 screen.orientation 但没有 bridge 时，lock 返回可 then 的对象且不抛错
            cx.evaluateString(scope, "window.screen = { orientation: {} };", "setup", 1, null)
            cx.evaluateString(scope, WebViewBridgeScripts.basicScript(BASIC), "basic", 1, null)
            cx.evaluateString(
                scope,
                "var lockDone = false; window.screen.orientation.lock('portrait').then(function() { lockDone = true; });",
                "lock",
                1,
                null,
            )
            assertTrue(evalBoolean(cx, scope, "lockDone === true"))
        }
    }

    @Test
    fun themeChangeScriptUsesCustomEventWithCreateEventFallback() {
        inRhino { cx, scope ->
            cx.evaluateString(
                scope,
                """
                    var dispatched = [];
                    var window = {
                        CustomEvent: function(type, init) {
                            this.type = type;
                            this.detail = init.detail;
                        },
                        dispatchEvent: function(e) { dispatched.push(e); return true; }
                    };
                """.trimIndent(),
                "setup",
                1,
                null,
            )
            cx.evaluateString(scope, WebViewBridgeScripts.themeChangeScript(true), "theme", 1, null)
            assertEquals(1, evalInt(cx, scope, "dispatched.length"))
            assertEquals("legado-theme-change", evalString(cx, scope, "dispatched[0].type"))
            assertTrue(evalBoolean(cx, scope, "dispatched[0].detail.dark === true"))
        }

        inRhino { cx, scope ->
            cx.evaluateString(
                scope,
                """
                    var dispatched = [];
                    var window = { dispatchEvent: function(e) { dispatched.push(e); return true; } };
                    var document = {
                        createEvent: function() {
                            return { initEvent: function(type) { this.type = type; } };
                        }
                    };
                """.trimIndent(),
                "setup",
                1,
                null,
            )
            cx.evaluateString(scope, WebViewBridgeScripts.themeChangeScript(false), "theme", 1, null)
            assertEquals("legado-theme-change", evalString(cx, scope, "dispatched[0].type"))
            assertTrue(evalBoolean(cx, scope, "dispatched[0].detail.dark === false"))
        }

        // 浏览器对象缺失时脚本必须静默结束，不能抛错影响页面
        inRhino { cx, scope ->
            cx.evaluateString(scope, "var window = {};", "setup", 1, null)
            cx.evaluateString(scope, WebViewBridgeScripts.themeChangeScript(true), "theme", 1, null)
        }
    }

    @Test
    fun selectionChangeScriptHandlesMissingSelectionOrBridge() {
        inRhino { cx, scope ->
            cx.evaluateString(
                scope,
                """
                    var listener = null;
                    var selected = [];
                    var document = {
                        addEventListener: function(name, fn) { if (name === 'selectionchange') listener = fn; }
                    };
                    var window = {
                        getSelection: function() { return { toString: function() { return 'hello'; } }; },
                        TextSelectionBridge: { onTextSelected: function(t) { selected.push(t); } }
                    };
                """.trimIndent(),
                "setup",
                1,
                null,
            )
            cx.evaluateString(
                scope,
                WebViewBridgeScripts.selectionChangeScript("TextSelectionBridge"),
                "selection",
                1,
                null,
            )
            assertTrue(evalBoolean(cx, scope, "typeof listener === 'function'"))
            cx.evaluateString(scope, "listener();", "trigger", 1, null)
            assertEquals("hello", evalString(cx, scope, "selected[0]"))

            cx.evaluateString(scope, "window.getSelection = function() { return null; };", "setup", 1, null)
            cx.evaluateString(scope, "listener();", "trigger", 1, null)
            assertEquals(1, evalInt(cx, scope, "selected.length"))

            cx.evaluateString(
                scope,
                "window.getSelection = function() { return { toString: function() { return 'again'; } }; };",
                "setup",
                1,
                null,
            )
            cx.evaluateString(scope, "window.TextSelectionBridge = undefined;", "setup", 1, null)
            cx.evaluateString(scope, "listener();", "trigger", 1, null)
            assertEquals(1, evalInt(cx, scope, "selected.length"))
        }
    }

    private fun injectionScopeScript(deferCallbacks: Boolean): String = """
        var calls = [];
        var cacheStore = {};
        var shouldFail = false;
        var window = {
            $JAVA: {
                request: function(funName, args, id) {
                    calls.push({ funName: funName, args: args, id: id });
                    cacheStore[id] = shouldFail
                        ? ('error:' + funName)
                        : ('value:' + funName + ':' + args.join('|'));
                    var ok = !shouldFail;
                    shouldFail = false;
                    ${if (deferCallbacks) "" else "window.$RESULT(id, ok);"}
                }
            },
            $SOURCE: { getKey: function() { return 'source-key'; } },
            $CACHE: {
                getFromMemory: function(id) { return cacheStore[id]; }
            }
        };
    """.trimIndent()

    private fun evictNativePromise(cx: Context, scope: Scriptable) {
        // Rhino 若无 Promise 则创建 undefined 全局；若未来 Rhino 支持 Promise，也强制走 ES5 fallback 分支。
        cx.evaluateString(scope, "Promise = undefined;", "promise", 1, null)
    }

    private fun pendingCallbackCount(cx: Context, scope: Scriptable): Int = evalInt(
        cx,
        scope,
        "(function() { var n = 0; for (var k in JSBridgeCallbacks) { " +
            "if (Object.prototype.hasOwnProperty.call(JSBridgeCallbacks, k)) n++; } return n; })()",
    )

    private fun inRhino(block: (Context, Scriptable) -> Unit) {
        val cx = ContextFactory().enterContext()
        try {
            cx.languageVersion = Context.VERSION_1_8
            cx.optimizationLevel = -1
            val scope = cx.initStandardObjects()
            block(cx, scope)
        } finally {
            Context.exit()
        }
    }

    private fun evalString(cx: Context, scope: Scriptable, expression: String): String =
        Context.toString(cx.evaluateString(scope, expression, "assert", 1, null))

    private fun evalInt(cx: Context, scope: Scriptable, expression: String): Int =
        Context.toNumber(cx.evaluateString(scope, expression, "assert", 1, null)).toInt()

    private fun evalBoolean(cx: Context, scope: Scriptable, expression: String): Boolean =
        Context.toBoolean(cx.evaluateString(scope, expression, "assert", 1, null))

    private companion object {
        const val JAVA = "jqabc123def456"
        const val SOURCE = "sqabc123def456"
        const val CACHE = "cqabc123def456"
        const val BASIC = "bqabc123def456"
        const val RESULT = "rqabc123def456"

        val ALL_BRIDGE_FUNCTIONS = listOf(
            "run",
            "ajaxAwait",
            "connectAwait",
            "getAwait",
            "headAwait",
            "postAwait",
            "webViewAwait",
            "webViewGetSourceAwait",
            "decryptStrAwait",
            "encryptBase64Await",
            "encryptHexAwait",
            "createSignHexAwait",
            "downloadFileAwait",
            "readTxtFileAwait",
            "importScriptAwait",
            "getStringAwait",
        )
    }
}
