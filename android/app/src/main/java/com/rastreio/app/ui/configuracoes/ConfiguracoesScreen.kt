package com.rastreio.app.ui.configuracoes

import com.rastreio.app.data.NivelAvisos
import android.os.Build
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.RadioButton
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalUriHandler
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import com.rastreio.app.BuildConfig
import com.rastreio.app.data.Config
import com.rastreio.app.data.ConfiguracoesRepository
import com.rastreio.app.data.Tema
import com.rastreio.app.data.Cofre
import com.rastreio.app.data.Sincronia
import com.rastreio.app.data.fontes.Email
import com.rastreio.app.data.fontes.Telegram
import com.rastreio.app.ui.theme.LocalCoresExtras
import androidx.compose.ui.text.input.PasswordVisualTransformation
import com.rastreio.app.ui.comum.appContainer
import com.rastreio.app.ui.comum.coresDaBarra
import com.rastreio.app.work.AtualizacaoWorker
import kotlinx.coroutines.launch

@OptIn(ExperimentalMaterial3Api::class, ExperimentalLayoutApi::class)
@Composable
fun ConfiguracoesScreen(aoVoltar: () -> Unit) {
    val repo = appContainer().config
    val config by repo.config.collectAsState(initial = null)
    val escopo = rememberCoroutineScope()
    val context = LocalContext.current
    val snackbar = remember { SnackbarHostState() }

    Scaffold(
        containerColor = Color.Transparent,
        topBar = {
            TopAppBar(
                title = { Text("Configurações") },
                colors = coresDaBarra(),
                navigationIcon = {
                    IconButton(onClick = aoVoltar) { Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = "Voltar") }
                },
            )
        },
        snackbarHost = { SnackbarHost(snackbar) },
    ) { padding ->
        val c = config ?: return@Scaffold
        Column(
            Modifier
                .fillMaxSize()
                .padding(padding)
                .verticalScroll(rememberScrollState())
                .padding(12.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            Secao("☁  Mesma lista no PC e no celular") { ContaConfig() }

            Secao("Atualização") {
                Text("Atualizar a cada", style = MaterialTheme.typography.bodyMedium)
                FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    Config.INTERVALOS.forEach { (min, texto) ->
                        FilterChip(
                            selected = c.intervaloMinutos == min,
                            onClick = { escopo.launch { repo.intervalo(min) } },
                            label = { Text(texto) },
                        )
                    }
                }
                OutlinedButton(onClick = {
                    AtualizacaoWorker.rodarAgora(context)
                    escopo.launch { snackbar.showSnackbar("Atualizando em segundo plano…") }
                }) { Text("Atualizar agora em segundo plano") }
            }

            Secao("Avisos") {
                Text("Ser avisado de", style = MaterialTheme.typography.bodyMedium)
                Column(Modifier.selectableGroup()) {
                    NivelAvisos.entries.forEach { n ->
                        Opcao(n.texto, c.avisos == n, n.detalhe) { escopo.launch { repo.avisos(n) } }
                    }
                }
                Chave("Notificações no celular", c.notificacoes) { escopo.launch { repo.notificacoes(it) } }
            }

            Secao("✈  Receber os avisos no Telegram") { Telegram(c, repo) }

            Secao("✉  Receber os avisos por e-mail") { EmailConfig(c, repo) }

            Secao("Aparência") {
                Column(Modifier.selectableGroup()) {
                    Tema.entries.forEach { t -> Opcao(t.texto, c.tema == t) { escopo.launch { repo.tema(t) } } }
                }
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
                    Chave("Cores do papel de parede (em vez do roxo)", c.coresDoSistema) { escopo.launch { repo.coresDoSistema(it) } }
                }
            }

            Text(
                "Rastreio de Encomendas ${BuildConfig.VERSION_NAME}",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.padding(4.dp),
            )
        }
    }
}

/** Conta do app (usuário e senha), como a janela "Conta do Rastreio" do PC. */
@Composable
private fun ContaConfig() {
    val container = appContainer()
    val conta = container.conta
    val e by conta.estado.collectAsState()
    val escopo = rememberCoroutineScope()
    var usuario by rememberSaveable { mutableStateOf(e.usuario) }
    var senha by remember { mutableStateOf("") }
    var mensagem by remember { mutableStateOf<String?>(null) }
    var ocupado by remember { mutableStateOf(false) }

    fun entrar(criar: Boolean) = escopo.launch {
        if (usuario.isBlank() || senha.isEmpty()) {
            mensagem = "Preencha usuário e senha."
            return@launch
        }
        ocupado = true
        mensagem = if (criar) "Criando a conta…" else "Entrando…"
        try {
            conta.entrar(usuario.trim(), senha, criar)
            senha = ""
            mensagem = "🔄  Juntando a lista deste celular com a da conta…"
            container.pacotes.sincronizarConta()
            mensagem = null
        } catch (x: Sincronia.Recusa) {
            mensagem = "⚠ " + x.message
        } finally {
            ocupado = false
        }
    }

    Text(
        "Entre com a mesma conta aqui e no app do PC: compra adicionada, renomeada, arquivada ou excluída de um lado " +
            "aparece do outro, com o rastreio mais recente. Os logins das lojas continuam separados em cada aparelho.",
        style = MaterialTheme.typography.bodySmall,
    )
    if (!e.conectada) {
        Text("Ainda não tem conta? Escolha um usuário e uma senha e toque em Criar conta.", style = MaterialTheme.typography.bodySmall)
        OutlinedTextField(
            value = usuario,
            onValueChange = { usuario = it },
            label = { Text("Usuário") },
            singleLine = true,
            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Email, autoCorrectEnabled = false),
            modifier = Modifier.fillMaxWidth(),
        )
        OutlinedTextField(
            value = senha,
            onValueChange = { senha = it },
            label = { Text("Senha (6 caracteres ou mais)") },
            singleLine = true,
            visualTransformation = PasswordVisualTransformation(),
            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Password),
            modifier = Modifier.fillMaxWidth(),
        )
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
            Button(enabled = !ocupado, onClick = { entrar(false) }) { Text("Entrar") }
            OutlinedButton(enabled = !ocupado, onClick = { entrar(true) }) { Text("Criar conta") }
            if (ocupado) CircularProgressIndicator(Modifier.width(20.dp).height(20.dp), strokeWidth = 2.dp)
        }
    } else {
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
            Button(enabled = !ocupado, onClick = {
                escopo.launch {
                    ocupado = true
                    mensagem = "🔄  Sincronizando…"
                    container.pacotes.sincronizarConta()
                    mensagem = null
                    ocupado = false
                }
            }) { Text("Sincronizar agora") }
            OutlinedButton(enabled = !ocupado, onClick = { conta.sair(); mensagem = null }) { Text("Sair da conta") }
            if (ocupado) CircularProgressIndicator(Modifier.width(20.dp).height(20.dp), strokeWidth = 2.dp)
        }
    }
    val erro = e.erro
    Text(
        mensagem ?: when {
            !e.conectada -> erro ?: "Desconectado: a lista fica só neste celular."
            else -> "✔ Conectado como ${e.usuario}." +
                (e.ultimaEm?.let { " Última sincronização: ${java.text.SimpleDateFormat("dd/MM HH:mm", java.util.Locale("pt", "BR")).format(java.util.Date(it))}." } ?: "") +
                (erro?.let { "\n⚠ $it" } ?: "")
        },
        style = MaterialTheme.typography.bodySmall,
        color = if (mensagem == null && erro != null) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.onSurfaceVariant,
    )
}

/** Mesmo passo a passo da janela "Avisos pelo Telegram" do PC. */
@Composable
private fun Telegram(c: Config, repo: ConfiguracoesRepository) {
    val escopo = rememberCoroutineScope()
    val uri = LocalUriHandler.current
    var token by rememberSaveable(c.telegramToken) { mutableStateOf(c.telegramToken) }
    var mensagem by remember { mutableStateOf<String?>(null) }
    var ocupado by remember { mutableStateOf(false) }
    val conectado = c.telegramChat != 0L && c.telegramToken.isNotBlank()

    Text(
        "1. No Telegram, abra o @BotFather, mande /newbot e escolha um nome para o seu bot.\n" +
            "2. Ele responde com um token (um texto comprido). Cole o token abaixo.\n" +
            "3. Abra o bot que você criou e mande qualquer mensagem (por exemplo /start).\n" +
            "4. Toque em Conectar.",
        style = MaterialTheme.typography.bodySmall,
    )
    TextButton(onClick = { uri.openUri(Telegram.BOT_FATHER) }) { Text("Abrir o @BotFather") }
    OutlinedTextField(
        value = token,
        onValueChange = { token = it.trim() },
        label = { Text("Token do bot") },
        placeholder = { Text("ex.: 123456789:AAE…") },
        singleLine = true,
        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Uri, autoCorrectEnabled = false),
        modifier = Modifier.fillMaxWidth(),
    )
    Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
        Button(enabled = !ocupado, onClick = {
            escopo.launch {
                ocupado = true
                mensagem = conectar(token, repo) { mensagem = it }
                ocupado = false
            }
        }) { Text("Conectar") }
        if (conectado) {
            OutlinedButton(enabled = !ocupado, onClick = {
                escopo.launch {
                    ocupado = true
                    val ok = Telegram.enviar(c.telegramToken, c.telegramChat, "📦 Teste do Rastreio de Encomendas")
                    mensagem = if (ok) "✔ Mensagem de teste enviada." else "Não consegui enviar. Confira a internet ou conecte de novo."
                    ocupado = false
                }
            }) { Text("Mandar teste") }
        }
        if (ocupado) CircularProgressIndicator(Modifier.width(20.dp).height(20.dp), strokeWidth = 2.dp)
    }
    if (conectado) {
        Chave("Mandar os avisos pelo Telegram", c.telegramAtivo) { escopo.launch { repo.telegramAtivo(it) } }
    }
    Text(
        mensagem ?: if (c.telegramPronto) {
            "Ligado: os avisos chegam também no Telegram${if (c.telegramNome.isNotBlank()) " de ${c.telegramNome}" else ""}."
        } else {
            "Desligado: os avisos aparecem só aqui no celular."
        },
        style = MaterialTheme.typography.bodySmall,
        color = MaterialTheme.colorScheme.onSurfaceVariant,
    )
}

/** Mesmo esquema da janela "Avisos por e-mail" do PC: conta, senha de app e destino; Conectar manda uma confirmação. */
@Composable
private fun EmailConfig(c: Config, repo: ConfiguracoesRepository) {
    val escopo = rememberCoroutineScope()
    val uri = LocalUriHandler.current
    var conta by rememberSaveable(c.emailConta) { mutableStateOf(c.emailConta) }
    var senha by remember { mutableStateOf("") }
    var para by rememberSaveable(c.emailPara) { mutableStateOf(c.emailPara) }
    var mensagem by remember { mutableStateOf<String?>(null) }
    var ocupado by remember { mutableStateOf(false) }

    Text(
        "Os avisos saem da sua própria conta de e-mail. A conta precisa de uma \"senha de app\" (não a senha normal):\n" +
            "1. Na Conta Google, ative a verificação em duas etapas (se ainda não tiver).\n" +
            "2. Abra \"Senhas de app\", crie uma com o nome Rastreio e copie as 16 letras.\n" +
            "3. Cole abaixo e toque em Conectar. A senha fica só neste celular, protegida pelo Android.",
        style = MaterialTheme.typography.bodySmall,
    )
    TextButton(onClick = { uri.openUri(Email.PAGINA_SENHA_GMAIL) }) { Text("Abrir \"Senhas de app\" do Google") }
    OutlinedTextField(
        value = conta,
        onValueChange = { conta = it.trim() },
        label = { Text("Seu e-mail (a conta que envia)") },
        placeholder = { Text("ex.: voce@gmail.com") },
        singleLine = true,
        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Email, autoCorrectEnabled = false),
        modifier = Modifier.fillMaxWidth(),
    )
    OutlinedTextField(
        value = senha,
        onValueChange = { senha = it },
        label = { Text("Senha de app") },
        placeholder = { Text(if (c.emailLigado) "(guardada — cole outra só se quiser trocar)" else "16 letras") },
        singleLine = true,
        visualTransformation = PasswordVisualTransformation(),
        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Password, autoCorrectEnabled = false),
        modifier = Modifier.fillMaxWidth(),
    )
    OutlinedTextField(
        value = para,
        onValueChange = { para = it.trim() },
        label = { Text("Mandar para (vazio = você mesmo)") },
        singleLine = true,
        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Email, autoCorrectEnabled = false),
        modifier = Modifier.fillMaxWidth(),
    )
    FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.Center) {
        Button(enabled = !ocupado, onClick = {
            escopo.launch {
                ocupado = true
                mensagem = conectarEmail(c, conta, senha, para, repo) { mensagem = it }
                if (mensagem?.startsWith("✔") == true) senha = ""
                ocupado = false
            }
        }) { Text("Conectar") }
        OutlinedButton(enabled = !ocupado && c.emailLigado, onClick = {
            escopo.launch {
                ocupado = true
                val erro = Email.enviar(
                    c.emailConta, Cofre.abrir(c.emailSenhaProtegida), c.emailPara,
                    "📦 Teste do Rastreio de Encomendas", "Os avisos estão chegando.",
                )
                mensagem = if (erro == null) "✔ E-mail de teste enviado." else "Não consegui enviar: $erro"
                ocupado = false
            }
        }) { Text("Enviar teste") }
        OutlinedButton(enabled = !ocupado && c.emailLigado, onClick = {
            escopo.launch {
                repo.emailAtivo(false)
                mensagem = null
            }
        }) { Text("Desligar") }
        if (ocupado) CircularProgressIndicator(Modifier.padding(top = 10.dp).width(20.dp).height(20.dp), strokeWidth = 2.dp)
    }
    val m = mensagem
    Text(
        m ?: if (c.emailLigado) {
            "✔ Ligado: os avisos também vão para ${c.emailPara.ifEmpty { c.emailConta }}."
        } else {
            "Desligado: os avisos aparecem só aqui no celular."
        },
        style = MaterialTheme.typography.bodySmall,
        color = when {
            m != null && !m.startsWith("✔") -> MaterialTheme.colorScheme.error
            c.emailLigado || m != null -> LocalCoresExtras.current.entregue
            else -> MaterialTheme.colorScheme.onSurfaceVariant
        },
    )
}

/** O ConectarAsync do PC: confere, manda a confirmação e só então guarda. Devolve a mensagem para a tela. */
private suspend fun conectarEmail(
    c: Config,
    conta: String,
    senha: String,
    para: String,
    repo: ConfiguracoesRepository,
    progresso: (String) -> Unit,
): String {
    if (!conta.contains('@') || (para.isNotEmpty() && !para.contains('@'))) return "Confira o e-mail."
    // Sem senha nova: reaproveita a guardada (só se a conta for a mesma).
    val reaproveitar = senha.isBlank() && c.emailSenhaProtegida.isNotEmpty() && conta.equals(c.emailConta, ignoreCase = true)
    if (senha.isBlank() && !reaproveitar) return "Cole a senha de app."
    progresso("Enviando e-mail de confirmação…")
    val protegida = if (reaproveitar) c.emailSenhaProtegida else Cofre.proteger(senha.trim())
    val erro = Email.enviar(
        conta, Cofre.abrir(protegida), para,
        "✅ Rastreio de Encomendas conectado", "Os avisos das suas encomendas vão chegar neste e-mail.",
    )
    if (erro != null) return "Não consegui enviar: $erro"
    repo.emailConectado(conta, para, protegida)
    return "✔ Conectado. Mandei um e-mail de confirmação para ${para.ifEmpty { conta }}."
}

private suspend fun conectar(token: String, repo: ConfiguracoesRepository, progresso: (String) -> Unit): String {
    if (token.isBlank()) return "Cole o token que o @BotFather mandou."
    progresso("Conferindo o token…")
    val bot = Telegram.nomeDoBot(token)
        ?: return "Esse token não funcionou. Confira se copiou inteiro (número, dois-pontos e o resto)."
    val conversa = Telegram.ultimaConversa(token)
        ?: return "Não chegou mensagem para o @$bot. Abra o @$bot no Telegram, mande /start e toque em Conectar de novo."
    val ok = Telegram.enviar(token, conversa.first, "✔ Conectado! Os avisos do Rastreio de Encomendas vão chegar aqui.")
    if (!ok) return "Achei a conversa, mas não consegui mandar a mensagem. Tente de novo."
    repo.telegramConectado(token, conversa.first, conversa.second)
    return "✔ Conectado ao @$bot. Mandei uma mensagem para você lá."
}

@Composable
private fun Secao(titulo: String, conteudo: @Composable () -> Unit) {
    Card(
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
        elevation = CardDefaults.cardElevation(defaultElevation = 1.dp),
        modifier = Modifier.fillMaxWidth(),
    ) {
        Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Text(titulo, style = MaterialTheme.typography.titleMedium, color = MaterialTheme.colorScheme.primary)
            conteudo()
        }
    }
}

@Composable
private fun Opcao(texto: String, selecionada: Boolean, detalhe: String? = null, aoEscolher: () -> Unit) {
    Row(
        Modifier
            .fillMaxWidth()
            .selectable(selected = selecionada, onClick = aoEscolher, role = Role.RadioButton)
            .padding(vertical = 6.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        RadioButton(selected = selecionada, onClick = null)
        Spacer(Modifier.width(12.dp))
        Column {
            Text(texto)
            if (detalhe != null) {
                Text(detalhe, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
        }
    }
}

@Composable
private fun Chave(texto: String, ligada: Boolean, aoMudar: (Boolean) -> Unit) {
    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
        Text(texto, Modifier.weight(1f))
        Switch(checked = ligada, onCheckedChange = aoMudar)
    }
}
