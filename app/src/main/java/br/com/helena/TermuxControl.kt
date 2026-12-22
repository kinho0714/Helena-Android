package br.com.helena

import android.app.PendingIntent
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Build
import androidx.core.content.ContextCompat
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.withTimeoutOrNull
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.util.concurrent.ConcurrentHashMap

// 0.8.3 · Frente A · Controlador da ponte no Termux pelo RUN_COMMAND documentado (com.termux.app.RunCommandService).
// - Só node + $HOME/helena-bridge/control.js com start|status|stop, projeto e perfil, em argv separados (sem shell).
//   Nenhum prompt, token ou texto do chat vira argumento. Não há terminal de execução arbitrária.
// - Acionado só com a laCreme visível (botões de Integrações). Nada é iniciado em segundo plano ou no boot.
// - Retorno por PendingIntent explícito para um receptor NÃO exportado do próprio app, mutável só para o Termux
//   preencher o resultado (exigido pelo RUN_COMMAND), único por pedido (nonce no endereço, que o preenchimento não altera)
//   e de uso único (FLAG_ONE_SHOT). O nonce precisa estar entre os pedidos gravados; repetido ou desconhecido é ignorado.
// - Processo encerrado no meio: o pedido fica gravado e o retorno, se chegar, vai para a caixa privada; sem retorno, a tela
//   pede Verificar (status, que não inicializa nada). Nunca repete start sozinho. Não prometemos execução permanente: o
//   Android pode encerrar o Termux, e a ponte precisa ser verificada de novo.

internal const val TermuxResultAction = "br.com.helena.TERMUX_RESULT"
private const val ExtraNonce = "br.com.helena.extra.CONTROL_NONCE"

/** Caixa do retorno: espera no processo vivo ou arquivo privado (processo recriado). Só o necessário, sem stderr. */
internal object TermuxInbox {
    private val waiters = ConcurrentHashMap<String, CompletableDeferred<TermuxRunResult?>>()

    fun expect(nonce: String): CompletableDeferred<TermuxRunResult?> = CompletableDeferred<TermuxRunResult?>().also { waiters[nonce] = it }
    fun forget(nonce: String) { waiters.remove(nonce) }

    fun deliver(context: Context, nonce: String, result: TermuxRunResult?) {
        val waiter = waiters.remove(nonce)
        if (waiter != null) { waiter.complete(result); return }
        // Sem quem espere (app recriado): guarda para a próxima leitura do canal, que confere o nonce gravado.
        synchronized(this) {
            val file = file(context)
            val list = runCatching { JSONArray(file.readText()) }.getOrDefault(JSONArray())
            val item = JSONObject().put("nonce", nonce).put("stdout", result?.stdout?.take(2048)).put("exit", result?.exitCode)
                .put("err", result?.err).put("errmsg", result?.errmsg?.take(200)).put("has", result != null)
            val next = JSONArray(); for (i in maxOf(0, list.length() - 7) until list.length()) next.put(list.get(i)); next.put(item)
            writeBrainFile(file, next.toString().toByteArray())
        }
    }

    /** Retornos guardados enquanto ninguém esperava. Lidos uma vez e apagados. */
    fun drain(context: Context): List<Pair<String, TermuxRunResult?>> = synchronized(this) {
        val file = file(context)
        if (!file.isFile) return emptyList()
        val list = runCatching { JSONArray(file.readText()) }.getOrDefault(JSONArray())
        file.delete()
        List(list.length()) { list.getJSONObject(it) }.mapNotNull { j ->
            val nonce = j.optString("nonce").takeIf(ControlNonce::matches) ?: return@mapNotNull null
            nonce to (if (!j.optBoolean("has")) null else TermuxRunResult(if (j.isNull("stdout")) null else j.optString("stdout"), 0,
                if (j.isNull("exit")) null else j.optInt("exit"), if (j.isNull("err")) null else j.optInt("err"), if (j.isNull("errmsg")) null else j.optString("errmsg")))
        }
    }

    private fun file(context: Context) = File(File(context.filesDir, "integrations").apply { mkdirs() }, "termux-inbox.json")
}

/** Receptor privado (exported=false): só o PendingIntent criado pelo app chega aqui. */
class TermuxResultReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        if (intent.action != TermuxResultAction) return
        val nonce = receiverNonce(intent.data?.scheme, intent.data?.host, intent.data?.pathSegments.orEmpty(), intent.getStringExtra(ExtraNonce)) ?: return
        val bundle = intent.getBundleExtra("result")
        val result = bundle?.let { b ->
            TermuxRunResult(b.getString("stdout"), b.getString("stderr")?.length ?: 0,
                if (b.containsKey("exitCode")) b.getInt("exitCode") else null, if (b.containsKey("err")) b.getInt("err") else null, b.getString("errmsg"))
        }
        TermuxInbox.deliver(context.applicationContext, nonce, result)
    }
}

internal class TermuxControl(private val context: Context) {
    fun installed(): Boolean = runCatching {
        if (Build.VERSION.SDK_INT >= 33) context.packageManager.getPackageInfo(TermuxPaths.Package, PackageManager.PackageInfoFlags.of(0))
        else @Suppress("DEPRECATION") context.packageManager.getPackageInfo(TermuxPaths.Package, 0)
        true
    }.getOrDefault(false)

    fun permitted(): Boolean = ContextCompat.checkSelfPermission(context, TermuxPaths.Permission) == PackageManager.PERMISSION_GRANTED

    /** 012 · Evidência do sistema, sem suposição: permissão registrada (definida pelo Termux) e pedida no manifesto mesclado. */
    fun diagnosis(): TermuxDiagnosis {
        val defined = runCatching { context.packageManager.getPermissionInfo(TermuxPaths.Permission, 0); true }.getOrDefault(false)
        val declared = runCatching {
            val info = if (Build.VERSION.SDK_INT >= 33) context.packageManager.getPackageInfo(context.packageName, PackageManager.PackageInfoFlags.of(PackageManager.GET_PERMISSIONS.toLong()))
                else @Suppress("DEPRECATION") context.packageManager.getPackageInfo(context.packageName, PackageManager.GET_PERMISSIONS)
            info.requestedPermissions?.contains(TermuxPaths.Permission) == true
        }.getOrDefault(false)
        return TermuxDiagnosis(installed(), defined, declared, permitted())
    }

    /**
     * Aciona o Termux uma vez e espera o retorno correlacionado (até [ControlReplyTimeout]). Devolve o resultado bruto ou
     * null (sem retorno). Erros de início (permissão, app em segundo plano, Termux ausente) voltam em [Result.failure].
     */
    suspend fun run(request: ControlRequest): Result<TermuxRunResult?> {
        val args = controlArguments(request.op, codexBridgeProject(request.projectId), request.profile)
        val callback = Intent(context, TermuxResultReceiver::class.java).setAction(TermuxResultAction)
            .setData(Uri.parse("lacreme-termux://result/${request.nonce}")).putExtra(ExtraNonce, request.nonce)
            .setPackage(context.packageName)
        val flags = PendingIntent.FLAG_ONE_SHOT or PendingIntent.FLAG_UPDATE_CURRENT or (if (Build.VERSION.SDK_INT >= 31) PendingIntent.FLAG_MUTABLE else 0)
        val pending = PendingIntent.getBroadcast(context, request.nonce.take(7).toInt(16), callback, flags)
        val intent = Intent("com.termux.RUN_COMMAND").setClassName(TermuxPaths.Package, TermuxPaths.Service)
            .putExtra("com.termux.RUN_COMMAND_PATH", TermuxPaths.Node)
            .putExtra("com.termux.RUN_COMMAND_ARGUMENTS", args.toTypedArray())
            .putExtra("com.termux.RUN_COMMAND_WORKDIR", TermuxPaths.BridgeDir)
            .putExtra("com.termux.RUN_COMMAND_BACKGROUND", true)
            .putExtra("com.termux.RUN_COMMAND_COMMAND_LABEL", "laCreme · ponte ${request.op.arg}")
            .putExtra("com.termux.RUN_COMMAND_PENDING_INTENT", pending)
        val waiter = TermuxInbox.expect(request.nonce)
        try {
            context.startForegroundService(intent)
        } catch (e: SecurityException) {
            TermuxInbox.forget(request.nonce); pending.cancel()
            return Result.failure(IllegalStateException("O Android recusou: falta a permissão “Executar comandos no Termux”. Use o fluxo manual ou conceda a permissão."))
        } catch (e: IllegalStateException) {
            // Inclui ForegroundServiceStartNotAllowedException (Android 12+/15): só com a laCreme visível.
            TermuxInbox.forget(request.nonce); pending.cancel()
            return Result.failure(IllegalStateException("O Android não permitiu acionar o Termux agora. Deixe a laCreme aberta na tela e tente de novo."))
        }
        val result = withTimeoutOrNull(ControlReplyTimeout) { waiter.await() }
        if (result == null) TermuxInbox.forget(request.nonce)
        return Result.success(result)
    }
}
