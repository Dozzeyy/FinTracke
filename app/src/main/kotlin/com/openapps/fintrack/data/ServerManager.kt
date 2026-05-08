package com.openapps.fintrack.data

import android.content.Context
import android.graphics.Bitmap
import android.util.Log
import com.auth0.jwt.JWT
import com.auth0.jwt.algorithms.Algorithm
import com.google.zxing.BarcodeFormat
import com.journeyapps.barcodescanner.BarcodeEncoder
import io.ktor.http.*
import io.ktor.serialization.kotlinx.json.*
import io.ktor.server.application.*
import io.ktor.server.auth.*
import io.ktor.server.auth.jwt.*
import io.ktor.server.engine.*
import io.ktor.server.netty.*
import io.ktor.server.plugins.contentnegotiation.*
import io.ktor.server.plugins.cors.routing.*
import io.ktor.server.request.*
import io.ktor.server.response.*
import io.ktor.server.routing.*
import kotlinx.coroutines.*
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.serialization.Serializable
import java.io.ByteArrayOutputStream
import java.io.File
import java.net.NetworkInterface
import java.security.KeyStore
import java.util.*
import java.util.concurrent.ConcurrentHashMap
import io.ktor.network.tls.certificates.*

@Serializable
data class TransactionDto(
    val id: Int = 0,
    val date: String,
    val time: String,
    val accountId: Int,
    val toAccountId: Int? = null,
    val categoryId: Int?,
    val amount: Double,
    val note: String?,
    val tags: String? = null,
    val transactionNumber: String? = null
)

@Serializable
data class CategoryDto(
    val id: Int = 0,
    val name: String,
    val type: String, // income, expense
    val description: String? = null,
    val isEnabled: Boolean = true
)

@Serializable
data class AccountDto(
    val id: Int = 0,
    val name: String,
    val type: String,
    val balance: Double
)

@Serializable
data class TagDto(
    val id: Int = 0,
    val name: String,
    val isEnabled: Boolean = true
)

class ServerManager(private val context: Context, private val dao: ExpenseDao) {

    private val _isRunning = MutableStateFlow(false)
    val isRunning = _isRunning.asStateFlow()

    private val _httpUrl = MutableStateFlow<String?>(null)
    val httpUrl = _httpUrl.asStateFlow()

    private val _httpsUrl = MutableStateFlow<String?>(null)
    val httpsUrl = _httpsUrl.asStateFlow()

    private var server: NettyApplicationEngine? = null
    private val serverScope = CoroutineScope(Dispatchers.IO + SupervisorJob())
    private val dbWriteMutex = Mutex()

    private val jwtSecret = UUID.randomUUID().toString()
    private val jwtIssuer = "fintrack-server"
    private val jwtAudience = "fintrack-client"
    private val jwtRealm = "fintrack"

    private val pendingPairings = ConcurrentHashMap<String, Boolean>()

    fun startServer(httpPort: Int = 8080, httpsPort: Int = 8443) {
        if (_isRunning.value) return

        val ip = getLocalIpAddress() ?: "127.0.0.1"
        _httpUrl.value = "http://$ip:$httpPort"
        _httpsUrl.value = "https://$ip:$httpsPort"

        val keyStoreFile = File(context.filesDir, "fintrack_keystore.jks")
        val password = "fintrack_pass"
        
        if (!keyStoreFile.exists()) {
            try {
                generateCertificate(
                    file = keyStoreFile,
                    keyAlias = "fintrack",
                    keyPassword = password,
                    jksPassword = password
                )
            } catch (e: Exception) {
                Log.e("ServerManager", "Failed to generate certificate", e)
            }
        }

        server = embeddedServer(Netty, environment = applicationEngineEnvironment {
            connector {
                port = httpPort
                host = "0.0.0.0"
            }
            
            if (keyStoreFile.exists()) {
                try {
                    val keyStore = try {
                        KeyStore.getInstance("JKS").apply {
                            keyStoreFile.inputStream().use { load(it, password.toCharArray()) }
                        }
                    } catch (e: Exception) {
                        KeyStore.getInstance("PKCS12").apply {
                            keyStoreFile.inputStream().use { load(it, password.toCharArray()) }
                        }
                    }

                    sslConnector(
                        keyStore = keyStore,
                        keyAlias = "fintrack",
                        keyStorePassword = { password.toCharArray() },
                        privateKeyPassword = { password.toCharArray() }
                    ) {
                        port = httpsPort
                        host = "0.0.0.0"
                    }
                } catch (e: Exception) {
                    Log.e("ServerManager", "Failed to setup SSL connector", e)
                }
            }

            module {
                install(ContentNegotiation) { json() }
                install(CORS) {
                    anyHost()
                    allowHeader(HttpHeaders.Authorization)
                    allowHeader(HttpHeaders.ContentType)
                    allowMethod(HttpMethod.Options)
                    allowMethod(HttpMethod.Put)
                    allowMethod(HttpMethod.Post)
                    allowMethod(HttpMethod.Delete)
                }
                install(Authentication) {
                    jwt("auth-jwt") {
                        realm = jwtRealm
                        verifier(
                            JWT.require(Algorithm.HMAC256(jwtSecret))
                                .withAudience(jwtAudience)
                                .withIssuer(jwtIssuer)
                                .build()
                        )
                        validate { credential ->
                            if (credential.payload.audience.contains(jwtAudience)) {
                                JWTPrincipal(credential.payload)
                            } else null
                        }
                    }
                }

                routing {
                    get("/") {
                        call.respondText(getWebClientHtml(), ContentType.Text.Html)
                    }

                    get("/pairing/new") {
                        val pairingId = UUID.randomUUID().toString()
                        pendingPairings[pairingId] = false
                        call.respond(mapOf("id" to pairingId))
                    }

                    get("/pairing/qr/{id}") {
                        val id = call.parameters["id"]
                        if (id != null && pendingPairings.containsKey(id)) {
                            try {
                                val qrBitmap = generateQrBitmap(id)
                                val stream = ByteArrayOutputStream()
                                qrBitmap.compress(Bitmap.CompressFormat.PNG, 100, stream)
                                call.respondBytes(stream.toByteArray(), ContentType.Image.PNG)
                            } catch (e: Exception) {
                                call.respond(HttpStatusCode.InternalServerError, "QR Generation failed")
                            }
                        } else {
                            call.respond(HttpStatusCode.NotFound)
                        }
                    }

                    get("/pairing/status/{id}") {
                        val id = call.parameters["id"]
                        if (id != null && pendingPairings[id] == true) {
                            pendingPairings.remove(id)
                            val jwtToken = JWT.create()
                                .withAudience(jwtAudience)
                                .withIssuer(jwtIssuer)
                                .withExpiresAt(Date(System.currentTimeMillis() + 7 * 24 * 60 * 60 * 1000)) // 1 week
                                .sign(Algorithm.HMAC256(jwtSecret))
                            call.respond(mapOf("token" to jwtToken))
                        } else if (id != null && pendingPairings.containsKey(id)) {
                            call.respond(mapOf("authorized" to false))
                        } else {
                            call.respond(HttpStatusCode.NotFound)
                        }
                    }

                    authenticate("auth-jwt") {
                        route("/api") {
                            get("/transactions") {
                                val transactions = dao.getAllTransactionsWithDetails().first()
                                call.respond(transactions.map { it.toDto() })
                            }
                            
                            post("/transactions") {
                                val dto = call.receive<TransactionDto>()
                                dbWriteMutex.withLock {
                                    dao.insertTransaction(dto.toEntity())
                                }
                                call.respond(HttpStatusCode.Created)
                            }

                            get("/categories") {
                                val categories = dao.getAllCategories().first()
                                call.respond(categories.map { it.toDto() })
                            }

                            get("/accounts") {
                                val balances = dao.getAccountBalances(java.time.LocalDate.now().toString()).first()
                                call.respond(balances.map { AccountDto(it.id, it.name, it.type, it.balance) })
                            }

                            get("/tags") {
                                val tags = dao.getAllTags().first()
                                call.respond(tags.map { TagDto(it.id, it.name, it.isEnabled) })
                            }
                        }
                    }
                }
            }
        })

        serverScope.launch {
            try {
                server?.start(wait = true)
            } catch (e: Exception) {
                Log.e("ServerManager", "Server failed to start", e)
                withContext(Dispatchers.Main) {
                    _isRunning.value = false
                }
            }
        }
        _isRunning.value = true
    }

    fun authorizePairing(pairingId: String): Boolean {
        if (pendingPairings.containsKey(pairingId)) {
            pendingPairings[pairingId] = true
            return true
        }
        return false
    }

    fun stopServer() {
        serverScope.launch {
            try {
                server?.stop(1000, 5000)
            } catch (e: Exception) {
                Log.e("ServerManager", "Error stopping server", e)
            }
            _isRunning.value = false
            _httpUrl.value = null
            _httpsUrl.value = null
            pendingPairings.clear()
        }
    }

    private fun getLocalIpAddress(): String? {
        try {
            val interfaces = NetworkInterface.getNetworkInterfaces()
            for (intf in interfaces) {
                val addrs = intf.inetAddresses
                for (addr in addrs) {
                    if (!addr.isLoopbackAddress && !addr.isLinkLocalAddress && addr.hostAddress.contains('.')) {
                        return addr.hostAddress
                    }
                }
            }
        } catch (ex: Exception) {
            Log.e("ServerManager", "Could not get IP address", ex)
        }
        return null
    }

    private fun generateQrBitmap(content: String): Bitmap {
        val encoder = BarcodeEncoder()
        return encoder.encodeBitmap(content, BarcodeFormat.QR_CODE, 400, 400)
    }

    private fun TransactionWithDetails.toDto() = TransactionDto(
        id = transaction.id,
        date = transaction.date,
        time = transaction.time,
        accountId = transaction.accountId,
        toAccountId = transaction.toAccountId,
        categoryId = transaction.categoryId,
        amount = transaction.amount,
        note = transaction.note,
        tags = transaction.tags,
        transactionNumber = transaction.transactionNumber
    )

    private fun TransactionDto.toEntity() = Transaction(
        id = id,
        date = date,
        time = time,
        accountId = accountId,
        toAccountId = toAccountId,
        categoryId = categoryId,
        amount = amount,
        note = note,
        tags = tags,
        transactionNumber = transactionNumber
    )

    private fun Category.toDto() = CategoryDto(
        id = id,
        name = name,
        type = type,
        description = description,
        isEnabled = isEnabled
    )

    private fun getWebClientHtml(): String {
        return """
            <!DOCTYPE html>
            <html lang="en">
            <head>
                <meta charset="UTF-8">
                <title>FinTrack Web</title>
                <meta name="viewport" content="width=device-width, initial-scale=1">
                <style>
                    :root {
                        --bg: #f8f9fa; --card-bg: white; --text: #212529; --border: #eee;
                        --primary: #0d6efd; --secondary: #6c757d; --income: #28a745; --expense: #dc3545;
                    }
                    [data-theme='oled'] {
                        --bg: #000000; --card-bg: #121212; --text: #e0e0e0; --border: #222;
                        --primary: #3d8bfd; --secondary: #adb5bd;
                    }
                    body { font-family: -apple-system, BlinkMacSystemFont, "Segoe UI", Roboto, Helvetica, Arial, sans-serif; padding: 0; margin: 0; background: var(--bg); color: var(--text); transition: all 0.3s; }
                    .header { background: var(--card-bg); padding: 12px 20px; border-bottom: 1px solid var(--border); display: flex; justify-content: space-between; align-items: center; position: sticky; top: 0; z-index: 100; }
                    .header h1 { margin: 0; font-size: 20px; color: var(--primary); }
                    .container { max-width: 800px; margin: 0 auto; padding: 20px; }
                    .card { background: var(--card-bg); padding: 24px; border-radius: 12px; box-shadow: 0 4px 12px rgba(0,0,0,0.1); margin-bottom: 24px; border: 1px solid var(--border); }
                    h3 { margin-top: 0; color: var(--text); }
                    .btn-group { display: grid; grid-template-columns: 1fr 1fr; gap: 16px; margin-top: 20px; }
                    .nav-btn { padding: 40px 20px; font-size: 18px; font-weight: 600; text-align: center; border-radius: 16px; border: 2px solid var(--primary); background: transparent; color: var(--primary); cursor: pointer; transition: all 0.2s; display: flex; flex-direction: column; align-items: center; justify-content: center; gap: 10px; }
                    .nav-btn:hover { background: var(--primary); color: white; }
                    
                    table { width: 100%; border-collapse: collapse; margin-top: 10px; }
                    th, td { text-align: left; padding: 14px; border-bottom: 1px solid var(--border); color: var(--text); }
                    th { color: var(--secondary); font-weight: 600; text-transform: uppercase; font-size: 12px; }
                    .income { color: var(--income); font-weight: bold; }
                    .expense { color: var(--expense); font-weight: bold; }
                    
                    #auth-section { text-align: center; margin-top: 40px; }
                    #qr-image { margin: 24px 0; border: 1px solid var(--border); border-radius: 12px; box-shadow: 0 2px 10px rgba(0,0,0,0.1); background: white; }
                    
                    input, select, button { padding: 14px; margin: 10px 0; display: block; width: 100%; box-sizing: border-box; border: 1px solid var(--border); border-radius: 8px; font-size: 16px; background: var(--card-bg); color: var(--text); }
                    button.submit-btn { background: var(--primary); color: white; border: none; cursor: pointer; font-weight: 600; margin-top: 20px; }
                    .theme-toggle { background: transparent; border: 1px solid var(--primary); color: var(--primary); padding: 8px 16px; width: auto; font-size: 14px; margin: 0; }
                    
                    .back-btn { background: transparent; color: var(--secondary); border: none; cursor: pointer; padding: 0; width: auto; margin-bottom: 20px; display: flex; align-items: center; gap: 5px; }
                    .type-selector { display: flex; gap: 10px; margin-bottom: 20px; }
                    .type-btn { flex: 1; padding: 10px; border-radius: 8px; border: 1px solid var(--border); background: var(--card-bg); cursor: pointer; color: var(--text); }
                    .type-btn.active { background: var(--primary); color: white; border-color: var(--primary); }
                    
                    .hidden { display: none !important; }
                    .loading { color: var(--secondary); font-style: italic; }
                </style>
            </head>
            <body>
                <div class="header">
                    <h1>FinTrack</h1>
                    <button class="theme-toggle" onclick="toggleTheme()" id="theme-btn">Switch to OLED Dark</button>
                </div>

                <div class="container">
                    <!-- Auth Section -->
                    <div id="auth-section" class="card">
                        <h3>Secure Login</h3>
                        <p>Open FinTrack on your phone, go to <b>Settings > Local Server</b> and scan this code to authorize access.</p>
                        <div id="qr-container">
                            <p class="loading">Initializing secure connection...</p>
                        </div>
                    </div>

                    <!-- Main Navigation -->
                    <div id="nav-screen" class="hidden">
                        <div class="btn-group">
                            <button class="nav-btn" onclick="showScreen('add-txn')">
                                <span style="font-size: 32px;">+</span>
                                Add Transaction
                            </button>
                            <button class="nav-btn" onclick="showScreen('view-txns')">
                                <span style="font-size: 32px;">☰</span>
                                View Transactions
                            </button>
                        </div>
                    </div>

                    <!-- Add Transaction Screen -->
                    <div id="add-txn-screen" class="hidden">
                        <button class="back-btn" onclick="showScreen('nav')">← Back to Menu</button>
                        <div class="card">
                            <h3>Add New Transaction</h3>
                            <div class="type-selector">
                                <button class="type-btn active" id="btn-expense" onclick="setTxnType('expense')">Expense</button>
                                <button class="type-btn" id="btn-income" onclick="setTxnType('income')">Income</button>
                                <button class="type-btn" id="btn-transfer" onclick="setTxnType('transfer')">Transfer</button>
                            </div>
                            <form id="txn-form">
                                <div style="display: flex; gap: 10px;">
                                    <input type="date" id="date" required style="flex:1;">
                                    <input type="time" id="time" required style="flex:1;">
                                </div>
                                <input type="number" step="0.01" id="amount" placeholder="0.00" required>
                                
                                <div id="account-row">
                                    <label id="account-label" style="font-size: 12px; color: var(--secondary);">Account</label>
                                    <select id="account" required></select>
                                </div>

                                <div id="to-account-row" class="hidden">
                                    <label style="font-size: 12px; color: var(--secondary);">To Account</label>
                                    <select id="to-account"></select>
                                </div>

                                <div id="category-row">
                                    <label style="font-size: 12px; color: var(--secondary);">Category</label>
                                    <select id="category" required></select>
                                </div>

                                <div id="tags-row">
                                    <label style="font-size: 12px; color: var(--secondary);">Tag (Optional)</label>
                                    <select id="tag"></select>
                                </div>

                                <input type="text" id="note" placeholder="What was this for?">
                                <button type="submit" class="submit-btn">Save Transaction</button>
                            </form>
                        </div>
                    </div>

                    <!-- View Transactions Screen -->
                    <div id="view-txns-screen" class="hidden">
                        <button class="back-btn" onclick="showScreen('nav')">← Back to Menu</button>
                        <div class="card">
                            <h3>Transaction History</h3>
                            <div id="txn-list-container">
                                <table id="txn-table">
                                    <thead>
                                        <tr>
                                            <th>Date</th>
                                            <th>Category</th>
                                            <th>Amount</th>
                                            <th>Note</th>
                                        </tr>
                                    </thead>
                                    <tbody></tbody>
                                </table>
                            </div>
                        </div>
                    </div>
                </div>

                <script>
                    const API_BASE = window.location.origin;
                    let jwtToken = localStorage.getItem('fintrack_jwt');
                    let currentType = 'expense';
                    let pairingId = null;
                    let pollInterval = null;
                    let accounts = [];
                    let categories = [];
                    let tags = [];

                    function toggleTheme() {
                        const current = document.documentElement.getAttribute('data-theme');
                        const target = current === 'oled' ? 'light' : 'oled';
                        document.documentElement.setAttribute('data-theme', target);
                        localStorage.setItem('fintrack_theme', target);
                        updateThemeBtnText(target);
                    }

                    function updateThemeBtnText(theme) {
                        document.getElementById('theme-btn').innerText = theme === 'oled' ? 'Switch to Light' : 'Switch to OLED Dark';
                    }

                    function initTheme() {
                        const saved = localStorage.getItem('fintrack_theme') || 'light';
                        document.documentElement.setAttribute('data-theme', saved);
                        updateThemeBtnText(saved);
                    }

                    async function init() {
                        initTheme();
                        if (jwtToken) {
                            try {
                                const resp = await fetch(`${'$'}{API_BASE}/api/accounts`, {
                                    headers: { 'Authorization': `Bearer ${'$'}{jwtToken}` }
                                });
                                if (resp.ok) {
                                    showScreen('nav');
                                    loadBaseData();
                                    return;
                                }
                            } catch(e) {}
                        }
                        startPairing();
                    }

                    async function startPairing() {
                        try {
                            const resp = await fetch(`${'$'}{API_BASE}/pairing/new`);
                            const data = await resp.json();
                            pairingId = data.id;
                            document.getElementById('qr-container').innerHTML = `<img id="qr-image" src="${'$'}{API_BASE}/pairing/qr/${'$'}{pairingId}" width="300" height="300">`;
                            pollStatus();
                        } catch (e) {
                            document.getElementById('qr-container').innerText = 'Connection Error. Is the phone on same Wi-Fi?';
                        }
                    }

                    function pollStatus() {
                        if (pollInterval) clearInterval(pollInterval);
                        pollInterval = setInterval(async () => {
                            try {
                                const resp = await fetch(`${'$'}{API_BASE}/pairing/status/${'$'}{pairingId}`);
                                if (resp.ok) {
                                    const data = await resp.json();
                                    if (data.token) {
                                        jwtToken = data.token;
                                        localStorage.setItem('fintrack_jwt', jwtToken);
                                        clearInterval(pollInterval);
                                        showScreen('nav');
                                        loadBaseData();
                                    }
                                }
                            } catch (e) {}
                        }, 2000);
                    }

                    function showScreen(screen) {
                        document.getElementById('auth-section').classList.add('hidden');
                        document.getElementById('nav-screen').classList.add('hidden');
                        document.getElementById('add-txn-screen').classList.add('hidden');
                        document.getElementById('view-txns-screen').classList.add('hidden');

                        if (screen === 'nav') document.getElementById('nav-screen').classList.remove('hidden');
                        if (screen === 'add-txn') {
                            document.getElementById('add-txn-screen').classList.remove('hidden');
                            resetForm();
                        }
                        if (screen === 'view-txns') {
                            document.getElementById('view-txns-screen').classList.remove('hidden');
                            loadTransactions();
                        }
                    }

                    function resetForm() {
                        const now = new Date();
                        document.getElementById('date').value = now.toISOString().split('T')[0];
                        document.getElementById('time').value = now.toTimeString().slice(0, 5);
                        document.getElementById('amount').value = '';
                        document.getElementById('note').value = '';
                        setTxnType('expense');
                    }

                    function setTxnType(type) {
                        currentType = type;
                        document.querySelectorAll('.type-btn').forEach(b => b.classList.remove('active'));
                        document.getElementById('btn-' + type).classList.add('active');

                        const catRow = document.getElementById('category-row');
                        const toAccRow = document.getElementById('to-account-row');
                        const accLabel = document.getElementById('account-label');

                        if (type === 'transfer') {
                            catRow.classList.add('hidden');
                            toAccRow.classList.remove('hidden');
                            accLabel.innerText = 'From Account';
                        } else {
                            catRow.classList.remove('hidden');
                            toAccRow.classList.add('hidden');
                            accLabel.innerText = 'Account';
                            renderCategories();
                        }
                    }

                    async function loadBaseData() {
                        try {
                            const [accResp, catResp, tagResp] = await Promise.all([
                                authorizedFetch(`${'$'}{API_BASE}/api/accounts`),
                                authorizedFetch(`${'$'}{API_BASE}/api/categories`),
                                authorizedFetch(`${'$'}{API_BASE}/api/tags`)
                            ]);
                            accounts = await accResp.json();
                            categories = await catResp.json();
                            tags = await tagResp.json();
                            renderAccounts();
                            renderCategories();
                            renderTags();
                        } catch(e) { console.error(e); }
                    }

                    function renderAccounts() {
                        const s1 = document.getElementById('account');
                        const s2 = document.getElementById('to-account');
                        s1.innerHTML = s2.innerHTML = '<option value="">Select Account</option>';
                        accounts.forEach(a => {
                            const opt = `<option value="${'$'}{a.id}">${'$'}{a.name}</option>`;
                            s1.innerHTML += opt;
                            s2.innerHTML += opt;
                        });
                    }

                    function renderCategories() {
                        const s = document.getElementById('category');
                        s.innerHTML = '<option value="">Select Category</option>';
                        categories.filter(c => c.type === currentType).forEach(c => {
                            s.innerHTML += `<option value="${'$'}{c.id}">${'$'}{c.name}</option>`;
                        });
                    }

                    function renderTags() {
                        const s = document.getElementById('tag');
                        s.innerHTML = '<option value="">Select Tag</option>';
                        tags.filter(t => t.isEnabled).forEach(t => {
                            s.innerHTML += `<option value="${'$'}{t.id}">${'$'}{t.name}</option>`;
                        });
                    }

                    async function loadTransactions() {
                        const tbody = document.querySelector('#txn-table tbody');
                        tbody.innerHTML = '<tr><td colspan="4" class="loading">Loading...</td></tr>';
                        try {
                            const resp = await authorizedFetch(`${'$'}{API_BASE}/api/transactions`);
                            const txns = await resp.json();
                            tbody.innerHTML = '';
                            txns.slice(0, 50).forEach(t => {
                                const row = tbody.insertRow();
                                row.insertCell().innerHTML = `<span>${'$'}{t.date}</span><br><small style="color:var(--secondary)">${'$'}{t.time}</small>`;
                                row.insertCell().innerText = t.categoryName || 'Transfer';
                                const amtCell = row.insertCell();
                                amtCell.innerText = t.amount.toLocaleString();
                                amtCell.className = t.categoryType === 'income' ? 'income' : 'expense';
                                row.insertCell().innerText = t.note || '';
                            });
                        } catch(e) { tbody.innerHTML = '<tr><td colspan="4">Error loading data</td></tr>'; }
                    }

                    async function authorizedFetch(url, options = {}) {
                        options.headers = {
                            ...options.headers,
                            'Authorization': `Bearer ${'$'}{jwtToken}`,
                            'Content-Type': 'application/json'
                        };
                        const resp = await fetch(url, options);
                        if (resp.status === 401) {
                            localStorage.removeItem('fintrack_jwt');
                            window.location.reload();
                        }
                        return resp;
                    }

                    document.getElementById('txn-form').onsubmit = async (e) => {
                        e.preventDefault();
                        const tagId = document.getElementById('tag').value;
                        const data = {
                            date: document.getElementById('date').value,
                            time: document.getElementById('time').value,
                            amount: parseFloat(document.getElementById('amount').value),
                            categoryId: currentType !== 'transfer' ? parseInt(document.getElementById('category').value) : null,
                            accountId: parseInt(document.getElementById('account').value),
                            toAccountId: currentType === 'transfer' ? parseInt(document.getElementById('to-account').value) : null,
                            note: document.getElementById('note').value,
                            tags: tagId ? tagId.toString() : null
                        };
                        
                        try {
                            const resp = await authorizedFetch(`${'$'}{API_BASE}/api/transactions`, {
                                method: 'POST',
                                body: JSON.stringify(data)
                            });
                            if (resp.ok) {
                                alert('Transaction Saved!');
                                showScreen('nav');
                            } else {
                                alert('Save failed: ' + await resp.text());
                            }
                        } catch (err) { alert('Network error'); }
                    };

                    init();
                </script>
            </body>
            </html>
        """.trimIndent()
    }

    companion object {
        @Volatile
        private var INSTANCE: ServerManager? = null

        fun getInstance(context: Context, dao: ExpenseDao): ServerManager {
            return INSTANCE ?: synchronized(this) {
                INSTANCE ?: ServerManager(context.applicationContext, dao).also { INSTANCE = it }
            }
        }
    }
}
