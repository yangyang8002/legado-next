package io.legado.app.help.webView

/**
 * Pure JS source builders for the WebView <-> Kotlin bridge and the small page polyfills.
 *
 * 所有脚本都必须保持 ES5 语法：Android 10（API 29）设备上仍可能运行较旧的 Chromium 或华为
 * WebView，`?.`、`??`、箭头函数、`const`/`let`、展开/剩余参数会在解析阶段失败，页面里
 * 所有书源 JS 桥接（run/ajaxAwait/...）会一起失效。这里不依赖 Android API，JVM 测试可以
 * 直接渲染、静态检查并在 Rhino 中执行脚本。
 *
 * 约定：
 * - 随机接口名由 [WebJsExtensions] 生成后传入；脚本只读取一次 `window.<name>` 并立即
 *   `delete window.<name>`，与旧实现一致，避免页面脚本拿到桥对象。
 * - 局部变量名 `java` / `source` / `cache` 是 preloadJs 的既有契约，不能改名。
 */
object WebViewBridgeScripts {

    fun injectionAssignments(cacheName: String, sourceName: String, javaName: String): String =
        "try{var cache=$cacheName,source=$sourceName,java=$javaName;}catch(e){}"

    fun injectionScript(
        javaName: String,
        sourceName: String,
        cacheName: String,
        resultName: String,
    ): String = buildString {
        appendLine(requestIdScript())
        appendLine(paramsScript())
        appendLine(promiseScript())
        appendLine("var JSBridgeCallbacks = {};")
        appendLine(captureWindowPropertyScript("java", javaName))
        appendLine(captureWindowPropertyScript("source", sourceName))
        appendLine(captureWindowPropertyScript("cache", cacheName))
        appendLine(callBridgeScript())
        appendLine(RUN_SCRIPT)
        for (funName in VARIADIC_BRIDGE_FUNCTIONS) {
            appendLine(variadicBridgeFunctionScript(funName))
        }
        appendLine(STRING_ARG_BRIDGE_FUNCTIONS.joinToString("\n") { (funName, argName) ->
            fixedArgBridgeFunctionScript(funName, argName)
        })
        appendLine(resultHandlerScript(resultName))
    }

    /**
     * 旧 JS_INJECTION2：只暴露 `run`（无 source/cache 之外的桥）。保留给兼容调用方。
     */
    fun runOnlyInjectionScript(
        javaName: String,
        cacheName: String,
        resultName: String,
    ): String = buildString {
        appendLine(requestIdScript())
        appendLine(promiseScript())
        appendLine("var JSBridgeCallbacks = {};")
        appendLine(captureWindowPropertyScript("java", javaName))
        appendLine(captureWindowPropertyScript("cache", cacheName))
        appendLine(callBridgeScript())
        appendLine(RUN_SCRIPT)
        appendLine(resultHandlerScript(resultName))
    }

    /**
     * `screen.orientation.lock/unlock` 与 `window.close` 的 polyfill。
     * 任何一项缺失或只读都不能让脚本抛错：旧 WebView 可能没有 `screen.orientation`，
     * 某些内核的 `window.close` / orientation 属性也不可写。缺 Promise 时返回最小 thenable。
     */
    fun basicScript(basicName: String): String = """
        (function() {
            function callBridge(method, arg) {
                var bridge = window.$basicName;
                if (!bridge || typeof bridge[method] !== 'function') return;
                try {
                    if (arguments.length > 1) {
                        bridge[method](arg);
                    } else {
                        bridge[method]();
                    }
                } catch (e) {}
            }
            function resolvedPromise() {
                if (typeof Promise === 'function') {
                    return Promise.resolve();
                }
                var thenable = {
                    then: function(onFulfilled) {
                        if (typeof onFulfilled === 'function') {
                            onFulfilled();
                        }
                        return thenable;
                    },
                    'catch': function() {
                        return thenable;
                    }
                };
                return thenable;
            }
            try {
                if (window.screen && window.screen.orientation) {
                    try {
                        window.screen.orientation.lock = function(orientation) {
                            callBridge('lockOrientation', orientation);
                            return resolvedPromise();
                        };
                    } catch (e) {}
                    try {
                        window.screen.orientation.unlock = function() {
                            callBridge('lockOrientation', 'unlock');
                            return resolvedPromise();
                        };
                    } catch (e) {}
                }
            } catch (e) {}
            try {
                window.close = function() {
                    callBridge('onCloseRequested');
                };
            } catch (e) {}
        })();
    """.trimIndent()

    /**
     * `applyDayNight` 通知页面主题变化；`CustomEvent` 构造器不可用时退回 `createEvent`，
     * 整个脚本用 try/catch 包住，失败不影响页面其它脚本。
     */
    fun themeChangeScript(isDark: Boolean): String = """
        (function() {
            try {
                var detail = { dark: $isDark };
                var event = null;
                if (typeof window.CustomEvent === 'function') {
                    event = new window.CustomEvent('legado-theme-change', { detail: detail });
                } else if (document.createEvent) {
                    event = document.createEvent('Event');
                    event.initEvent('legado-theme-change', false, false);
                    try {
                        event.detail = detail;
                    } catch (e) {}
                }
                if (event && typeof window.dispatchEvent === 'function') {
                    window.dispatchEvent(event);
                }
            } catch (e) {}
        })();
    """.trimIndent()

    /**
     * VisibleWebView 的选区监听；不依赖 `const`，选区和桥都显式判空。
     */
    fun selectionChangeScript(bridgeName: String): String = """
        document.addEventListener('selectionchange', function() {
            var selection = window.getSelection ? window.getSelection() : null;
            var text = selection && typeof selection.toString === 'function' ? selection.toString() : '';
            if (!text) return;
            var bridge = window.$bridgeName;
            if (bridge && typeof bridge.onTextSelected === 'function') {
                bridge.onTextSelected(text);
            }
        });
    """.trimIndent()

    /**
     * preloadJs / JS_INJECTION 的统一包裹：ES5 函数 IIFE，替代旧代码里的箭头 IIFE。
     * 调用方在 `<script>` 或 `WebResourceResponse` 中输出返回值。
     */
    fun preloadScript(injectionScript: String, preloadJs: String?): String =
        "(function() {\n$injectionScript\n${preloadJs.orEmpty()}\n})();"

    /**
     * 异步桥回调 `window.<resultName>(id, success)`，对 id 做 JS 单引号字符串转义。
     */
    fun resultCallbackScript(resultName: String, requestId: String, success: Boolean): String =
        "window.$resultName('${escapeJsSingleQuoted(requestId)}', $success);"

    private fun escapeJsSingleQuoted(value: String): String = buildString(value.length) {
        for (ch in value) {
            when (ch) {
                '\\' -> append("\\\\")
                '\'' -> append("\\'")
                '\n' -> append("\\n")
                '\r' -> append("\\r")
                '\u2028' -> append("\\u2028")
                '\u2029' -> append("\\u2029")
                else -> append(ch)
            }
        }
    }

    private fun requestIdScript(): String = """
        var requestId = function(n) {
            return 'req_' + n + '_' + Date.now() + '_' + Math.random().toString(36).slice(-3);
        };
    """.trimIndent()

    private fun paramsScript(): String = """
        var params = function(a) {
            var out = [];
            for (var i = 0; i < a.length; i++) {
                var p = a[i];
                out.push(p != null && typeof p.toString === 'function' ? p.toString() : null);
            }
            return out;
        };
    """.trimIndent()

    /**
     * 原生 Promise 存在时原样使用，保持异步/微任务语义；仅在缺失 Promise 时退回最小
     * thenable，保证 `run(...).then(...)` / `.catch(...)` 仍能工作而不是抛 ReferenceError。
     */
    private fun promiseScript(): String = """
        var BridgePromise = (function() {
            if (typeof Promise === 'function') {
                return Promise;
            }
            function SimplePromise(executor) {
                var state = 0;
                var value;
                var handlers = [];
                var self = this;
                function runHandler(handler) {
                    var callback = state === 1 ? handler.onFulfilled : handler.onRejected;
                    if (typeof callback !== 'function') {
                        if (state === 1) {
                            handler.resolve(value);
                        } else {
                            handler.reject(value);
                        }
                        return;
                    }
                    try {
                        var result = callback(value);
                        if (result && typeof result.then === 'function') {
                            result.then(handler.resolve, handler.reject);
                        } else {
                            handler.resolve(result);
                        }
                    } catch (e) {
                        handler.reject(e);
                    }
                }
                function flush() {
                    if (state === 0 || handlers.length === 0) return;
                    var queue = handlers;
                    handlers = [];
                    for (var i = 0; i < queue.length; i++) {
                        runHandler(queue[i]);
                    }
                }
                function settle(nextState, nextValue) {
                    if (state !== 0) return;
                    state = nextState;
                    value = nextValue;
                    flush();
                }
                this.then = function(onFulfilled, onRejected) {
                    return new SimplePromise(function(resolve, reject) {
                        handlers.push({
                            onFulfilled: onFulfilled,
                            onRejected: onRejected,
                            resolve: resolve,
                            reject: reject
                        });
                        flush();
                    });
                };
                this['catch'] = function(onRejected) {
                    return self.then(undefined, onRejected);
                };
                try {
                    executor(function(v) { settle(1, v); }, function(e) { settle(2, e); });
                } catch (e) {
                    settle(2, e);
                }
            }
            return SimplePromise;
        })();
    """.trimIndent()

    private fun captureWindowPropertyScript(localName: String, windowName: String): String = """
        var $localName = window.$windowName;
        try { delete window.$windowName; } catch (e) {}
    """.trimIndent()

    private fun callBridgeScript(): String = """
        function callBridge(funName, args) {
            return new BridgePromise(function(resolve, reject) {
                var id = requestId(funName);
                JSBridgeCallbacks[id] = { resolve: resolve, reject: reject };
                if (!java || typeof java.request !== 'function') {
                    delete JSBridgeCallbacks[id];
                    reject(new Error('JS bridge is unavailable: ' + funName));
                    return;
                }
                try {
                    java.request(funName, args, id);
                } catch (e) {
                    delete JSBridgeCallbacks[id];
                    reject(e);
                }
            });
        }
    """.trimIndent()

    private fun variadicBridgeFunctionScript(funName: String): String = """
        function $funName() {
            return callBridge("$funName", params(arguments));
        }
    """.trimIndent()

    private fun fixedArgBridgeFunctionScript(funName: String, argName: String): String = """
        function $funName($argName) {
            return callBridge("$funName", [String($argName)]);
        }
    """.trimIndent()

    private fun resultHandlerScript(resultName: String): String = """
        window.$resultName = function(id, success) {
            var callBack = JSBridgeCallbacks[id];
            if (callBack) {
                var result;
                try {
                    result = cache && typeof cache.getFromMemory === 'function' ? cache.getFromMemory(id) : null;
                } catch (e) {
                    result = e;
                }
                if (success) {
                    callBack.resolve(result);
                } else {
                    callBack.reject(result);
                }
                delete JSBridgeCallbacks[id];
            }
        };
    """.trimIndent()

    private val VARIADIC_BRIDGE_FUNCTIONS = listOf(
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
        "getStringAwait",
    )

    private val STRING_ARG_BRIDGE_FUNCTIONS = listOf(
        "downloadFileAwait" to "url",
        "readTxtFileAwait" to "path",
        "importScriptAwait" to "url",
    )

    private val RUN_SCRIPT = """
        function run(jsCode) {
            return callBridge("run", [String(jsCode)]);
        }
    """.trimIndent()
}
