package com.dparadox.bondcam.telegram

import com.dparadox.bondcam.core.common.describe
import java.lang.reflect.Array as ReflectArray
import java.lang.reflect.Field
import java.lang.reflect.InvocationHandler
import java.lang.reflect.Modifier
import java.lang.reflect.Proxy
import java.util.Base64
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.LinkedBlockingQueue
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicInteger
import org.json.JSONArray
import org.json.JSONObject
import timber.log.Timber

/**
 * How [TdlibGateway] talks to TDLib: JSON text in, JSON text out (the shape of TDLib's JSON interface).
 *
 * Two implementations, both reflective so the project compiles with no TDLib on the classpath:
 *  - [JsonClientTransport]: org.drinkless.tdlib.JsonClient, when the TDLib build contains it.
 *  - [TypedClientTransport]: org.drinkless.tdlib.Client + TdApi, which every TDLib Android build contains.
 *    JSON is converted to and from TdApi objects by reflection ([TdJson]), so no TdApi constructor is
 *    referenced and the code does not depend on the TDLib version.
 */
internal interface TdJsonTransport {
    fun newClient(): Int
    fun send(clientId: Int, request: String)
    fun receive(timeoutSeconds: Double): String?
    fun execute(request: String)
}

internal object TdTransports {
    private const val JSON_CLIENT = "org.drinkless.tdlib.JsonClient"
    private const val CLIENT = "org.drinkless.tdlib.Client"
    private const val QUIET_LOG = """{"@type":"setLogVerbosityLevel","new_verbosity_level":1}"""

    /** True when any usable TDLib Java entry point is on the classpath. */
    fun isAvailable(): Boolean = exists(JSON_CLIENT) || exists(CLIENT)

    private fun exists(name: String): Boolean = try {
        Class.forName(name)
        true
    } catch (t: Throwable) {
        false
    }

    /** JsonClient if it really works, otherwise the typed Client adapter. Throws if neither can be used. */
    fun open(): TdJsonTransport {
        val json = try {
            JsonClientTransport().also { it.execute(QUIET_LOG) }
        } catch (t: Throwable) {
            Timber.i("TDLib JsonClient not usable (%s), using the typed Client adapter", t.describe())
            null
        }
        return json ?: TypedClientTransport().also { it.execute(QUIET_LOG) }
    }
}

internal class JsonClientTransport : TdJsonTransport {
    private val cls = Class.forName("org.drinkless.tdlib.JsonClient")
    private val createClientId = cls.getMethod("createClientId")
    private val sendM = cls.getMethod("send", Int::class.javaPrimitiveType, String::class.java)
    private val receiveM = cls.getMethod("receive", Double::class.javaPrimitiveType)
    private val executeM = cls.getMethod("execute", String::class.java)

    override fun newClient(): Int = createClientId.invoke(null) as Int
    override fun send(clientId: Int, request: String) { sendM.invoke(null, clientId, request) }
    override fun receive(timeoutSeconds: Double): String? = receiveM.invoke(null, timeoutSeconds) as String?
    override fun execute(request: String) { executeM.invoke(null, request) }
}

internal class TypedClientTransport : TdJsonTransport {
    private val clientCls = Class.forName("org.drinkless.tdlib.Client")
    private val functionCls = Class.forName("org.drinkless.tdlib.TdApi\$Function")
    private val resultHandlerCls = Class.forName("org.drinkless.tdlib.Client\$ResultHandler")
    private val exceptionHandlerCls = Class.forName("org.drinkless.tdlib.Client\$ExceptionHandler")
    private val createM = clientCls.getMethod("create", resultHandlerCls, exceptionHandlerCls, exceptionHandlerCls)
    private val sendM = clientCls.getMethod("send", functionCls, resultHandlerCls)
    private val executeM = clientCls.getMethod("execute", functionCls)

    private val queue = LinkedBlockingQueue<String>()
    private val clients = ConcurrentHashMap<Int, Any>()
    private val nextId = AtomicInteger(0)

    override fun newClient(): Int {
        val id = nextId.incrementAndGet()
        val updates = handler(resultHandlerCls) { args -> args.firstOrNull()?.let { push(it, null, id) } }
        val ignored = handler(exceptionHandlerCls) { }
        clients[id] = createM.invoke(null, updates, ignored, ignored)!!
        return id
    }

    override fun send(clientId: Int, request: String) {
        val client = clients[clientId] ?: return
        val json = JSONObject(request)
        val extra = json.opt("@extra")
        json.remove("@extra")
        val type = json.optString("@type")
        fun fail(t: Throwable) {
            Timber.w("TDLib request %s failed to send: %s", type, t.describe())
            val error = JSONObject().put("@type", "error").put("code", 400)
                .put("message", "Request could not be sent ($type): ${t.javaClass.simpleName}")
            if (extra != null) error.put("@extra", extra)
            queue.offer(error.toString())
        }
        try {
            val function = TdJson.fromJson(json, functionCls)
            require(functionCls.isInstance(function)) { "not a TDLib function" }
            val callback = handler(resultHandlerCls) { args -> args.firstOrNull()?.let { push(it, extra, clientId) } }
            sendM.invoke(client, function, callback)
        } catch (t: Throwable) {
            fail(t)
        }
    }

    override fun receive(timeoutSeconds: Double): String? =
        queue.poll((timeoutSeconds * 1000).toLong(), TimeUnit.MILLISECONDS)

    override fun execute(request: String) {
        val function = TdJson.fromJson(JSONObject(request), functionCls)
        executeM.invoke(null, function)
    }

    private fun push(result: Any, extra: Any?, clientId: Int) {
        try {
            val json = TdJson.toJson(result)
            if (extra != null) json.put("@extra", extra)
            json.put("@client_id", clientId)
            queue.offer(json.toString())
        } catch (t: Throwable) {
            Timber.w("TDLib result could not be converted: %s", t.describe())
        }
    }

    private fun handler(type: Class<*>, onCall: (Array<out Any?>) -> Unit): Any =
        Proxy.newProxyInstance(
            type.classLoader,
            arrayOf(type),
            InvocationHandler { self, method, args ->
                when (method.name) {
                    "hashCode" -> System.identityHashCode(self)
                    "equals" -> self === args?.firstOrNull()
                    "toString" -> "TdHandler"
                    else -> {
                        onCall(args ?: emptyArray())
                        null
                    }
                }
            },
        )
}

/**
 * JSON <-> TdApi conversion by reflection. JSON uses TDLib's names (snake_case fields, "@type" in lowerCamelCase);
 * TdApi classes are org.drinkless.tdlib.TdApi.<UpperCamelCase> with public camelCase fields.
 * Unknown JSON keys are ignored, which lets the gateway send both the old and the new form of a field.
 */
internal object TdJson {
    private const val PREFIX = "org.drinkless.tdlib.TdApi\$"
    private val classes = ConcurrentHashMap<String, Class<*>>()
    private val fieldCache = ConcurrentHashMap<Class<*>, List<Field>>()

    fun fromJson(json: JSONObject, expected: Class<*>?): Any {
        val type = json.optString("@type")
        val cls = when {
            type.isNotEmpty() -> classes.getOrPut(type) { Class.forName(PREFIX + type.replaceFirstChar { it.uppercaseChar() }) }
            expected != null -> expected
            else -> throw IllegalArgumentException("missing @type")
        }
        val obj = cls.getDeclaredConstructor().newInstance()
        for (field in fieldsOf(cls)) {
            val key = snake(field.name)
            if (!json.has(key) || json.isNull(key)) continue
            field.set(obj, decode(json.get(key), field.type))
        }
        return obj
    }

    fun toJson(obj: Any): JSONObject {
        val cls = obj.javaClass
        val out = JSONObject().put("@type", cls.simpleName.replaceFirstChar { it.lowercaseChar() })
        for (field in fieldsOf(cls)) {
            val value = field.get(obj) ?: continue
            out.put(snake(field.name), encode(value))
        }
        return out
    }

    private fun fieldsOf(cls: Class<*>): List<Field> =
        fieldCache.getOrPut(cls) { cls.fields.filter { !Modifier.isStatic(it.modifiers) } }

    private fun decode(value: Any, type: Class<*>): Any? = when {
        type == Boolean::class.javaPrimitiveType -> value as? Boolean ?: value.toString().toBoolean()
        type == Int::class.javaPrimitiveType -> (value as? Number)?.toInt() ?: value.toString().toInt()
        type == Long::class.javaPrimitiveType -> (value as? Number)?.toLong() ?: value.toString().toLong()
        type == Double::class.javaPrimitiveType -> (value as? Number)?.toDouble() ?: value.toString().toDouble()
        type == String::class.java -> value.toString()
        type == ByteArray::class.java -> Base64.getDecoder().decode(value.toString())
        type.isArray -> {
            val array = value as JSONArray
            val component = type.componentType!!
            val out = ReflectArray.newInstance(component, array.length())
            for (i in 0 until array.length()) ReflectArray.set(out, i, decode(array.get(i), component))
            out
        }
        else -> fromJson(value as JSONObject, type)
    }

    private fun encode(value: Any): Any = when {
        value is Boolean || value is String || value is Int || value is Long -> value
        value is Double -> if (value.isNaN() || value.isInfinite()) 0.0 else value
        value is ByteArray -> Base64.getEncoder().encodeToString(value)
        value.javaClass.isArray -> {
            val out = JSONArray()
            for (i in 0 until ReflectArray.getLength(value)) out.put(encode(ReflectArray.get(value, i)))
            out
        }
        else -> toJson(value)
    }

    /** chatId -> chat_id */
    private fun snake(name: String): String = buildString {
        for (c in name) {
            if (c.isUpperCase()) {
                append('_')
                append(c.lowercaseChar())
            } else {
                append(c)
            }
        }
    }
}
