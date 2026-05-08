package com.openapps.fintrack.ui

import android.app.Activity
import android.app.DatePickerDialog
import android.app.TimePickerDialog
import android.content.Context
import android.content.ContextWrapper
import android.widget.Toast
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.google.zxing.BarcodeFormat
import com.journeyapps.barcodescanner.BarcodeEncoder
import com.openapps.fintrack.data.AccountBalance
import com.openapps.fintrack.data.TransactionWithDetails
import java.io.File
import java.time.LocalDate
import java.time.format.DateTimeFormatter
import java.time.temporal.TemporalAdjusters

@Composable
fun TransactionRow(detail: TransactionWithDetails, viewModel: ExpenseViewModel, showTxnNumber: Boolean = false) {
    val transaction = detail.transaction
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .padding(vertical = 8.dp),
        horizontalArrangement = Arrangement.SpaceBetween
    ) {
        Column(modifier = Modifier.weight(1f)) {
            if (showTxnNumber && !transaction.transactionNumber.isNullOrEmpty()) {
                Text(
                    text = "Txn: ${transaction.transactionNumber}",
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.secondary
                )
            }
            Text(
                text = detail.categoryName ?: "Transfer",
                style = MaterialTheme.typography.bodyLarge
            )
            Text(
                text = "${transaction.date} | ${detail.accountName}${if (detail.toAccountName != null) " -> " + detail.toAccountName else ""}",
                style = MaterialTheme.typography.bodySmall,
                color = Color.Gray
            )
            if (!transaction.note.isNullOrEmpty()) {
                Text(
                    text = transaction.note,
                    style = MaterialTheme.typography.bodySmall,
                    color = Color.LightGray
                )
            }
        }
        Text(
            text = viewModel.formatAmount(transaction.amount),
            style = MaterialTheme.typography.bodyLarge,
            color = when (detail.categoryType) {
                "income" -> Color(0xFF4CAF50)
                "expense" -> Color.Red
                else -> Color(0xFF2196F3)
            }
        )
    }
}

@Composable
fun PieChart(data: List<Pair<String, Double>>, colors: List<Color>) {
    val total = data.sumOf { it.second }
    if (total <= 0.0) return

    Canvas(modifier = Modifier.size(150.dp)) {
        var startAngle = -90f
        data.forEachIndexed { index, pair ->
            val sweepAngle = (pair.second / total * 360).toFloat()
            drawArc(
                color = colors[index % colors.size],
                startAngle = startAngle,
                sweepAngle = sweepAngle,
                useCenter = true,
                size = Size(size.width, size.height)
            )
            startAngle += sweepAngle
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun TransactionHistoryView(viewModel: ExpenseViewModel, onOpenDrawer: (() -> Unit)? = null) {
    var month by remember { mutableStateOf(LocalDate.now()) }
    var startDate by remember { mutableStateOf(month.withDayOfMonth(1).format(DateTimeFormatter.ISO_DATE)) }
    var endDate by remember { mutableStateOf(month.with(TemporalAdjusters.lastDayOfMonth()).format(DateTimeFormatter.ISO_DATE)) }
    var showFilterDialog by remember { mutableStateOf(false) }
    val filterTypes = remember { mutableStateListOf("All") }
    
    val transactions by viewModel.getFilteredTransactions(startDate, endDate).collectAsState(initial = emptyList())
    val context = LocalContext.current

    val filteredTransactions = remember(transactions, filterTypes.toList()) {
        if (filterTypes.contains("All")) transactions
        else {
            transactions.filter {
                (filterTypes.contains("Income") && it.categoryType == "income") ||
                (filterTypes.contains("Expense") && it.categoryType == "expense") ||
                (filterTypes.contains("Transfer") && it.categoryType == null)
            }
        }
    }

    Column(modifier = Modifier.fillMaxSize()) {
        Row(modifier = Modifier.fillMaxWidth().padding(8.dp), horizontalArrangement = Arrangement.Start, verticalAlignment = Alignment.CenterVertically) {
            if (onOpenDrawer != null) {
                IconButton(onClick = onOpenDrawer) {
                    Icon(Icons.Default.Menu, "Menu")
                }
            }
        }

        // Month Navigation (like analysis tab)
        Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp)) {
            IconButton(onClick = { 
                month = month.minusMonths(1)
                startDate = month.withDayOfMonth(1).format(DateTimeFormatter.ISO_DATE)
                endDate = month.with(TemporalAdjusters.lastDayOfMonth()).format(DateTimeFormatter.ISO_DATE)
            }) { Icon(Icons.Default.ChevronLeft, "") }
            
            Text(
                month.format(DateTimeFormatter.ofPattern("MMMM yyyy")), 
                modifier = Modifier.weight(1f).clickable { showFilterDialog = true }, 
                textAlign = androidx.compose.ui.text.style.TextAlign.Center
            )
            
            IconButton(onClick = { 
                month = month.plusMonths(1)
                startDate = month.withDayOfMonth(1).format(DateTimeFormatter.ISO_DATE)
                endDate = month.with(TemporalAdjusters.lastDayOfMonth()).format(DateTimeFormatter.ISO_DATE)
            }) { Icon(Icons.Default.ChevronRight, "") }

            IconButton(onClick = { showFilterDialog = true }) {
                Icon(Icons.Default.DateRange, contentDescription = "Filter")
            }

            IconButton(onClick = { 
                exportToLocalPath(context, filteredTransactions, "CSV")
            }) {
                Icon(Icons.Default.FileDownload, contentDescription = "Export")
            }
        }

        Row(modifier = Modifier.fillMaxWidth().padding(horizontal = 8.dp), horizontalArrangement = Arrangement.spacedBy(4.dp)) {
            listOf("All", "Income", "Expense", "Transfer").forEach { type ->
                val isSelected = filterTypes.contains(type)
                FilterChip(
                    selected = isSelected,
                    onClick = { 
                        if (type == "All") {
                            filterTypes.clear()
                            filterTypes.add("All")
                        } else {
                            if (isSelected) {
                                filterTypes.remove(type)
                            } else {
                                filterTypes.remove("All")
                                filterTypes.add(type)
                            }
                            if (filterTypes.isEmpty()) filterTypes.add("All")
                        }
                    },
                    label = { Text(type, style = MaterialTheme.typography.labelSmall) }
                )
            }
        }
        
        LazyColumn(modifier = Modifier.fillMaxSize().padding(horizontal = 16.dp)) {
            items(filteredTransactions) { detail ->
                Box(modifier = Modifier.clickable { viewModel.selectedTransactionDetail = detail }) {
                    TransactionRow(detail = detail, viewModel = viewModel, showTxnNumber = true)
                }
                Divider(modifier = Modifier.padding(vertical = 4.dp))
            }
        }
    }
    
    if (showFilterDialog) {
        DateRangeFilterDialog(
            onDismiss = { showFilterDialog = false },
            onApply = { start, end ->
                startDate = start
                endDate = end
                showFilterDialog = false
            }
        )
    }
}

@Composable
fun AssetsLiabilitiesView(viewModel: ExpenseViewModel) {
    var asOfDate by remember { mutableStateOf(LocalDate.now().format(DateTimeFormatter.ISO_DATE)) }
    val balances by viewModel.getAccountBalances(asOfDate).collectAsState(initial = emptyList())
    var selectedAccountForDetail by remember { mutableStateOf<AccountBalance?>(null) }
    val context = LocalContext.current

    if (selectedAccountForDetail == null) {
        Column(modifier = Modifier.fillMaxSize()) {
            Row(modifier = Modifier.fillMaxWidth().padding(8.dp), horizontalArrangement = Arrangement.End, verticalAlignment = Alignment.CenterVertically) {
                Text(text = "As of: $asOfDate", modifier = Modifier.clickable {
                    val date = try { LocalDate.parse(asOfDate) } catch(e: Exception) { LocalDate.now() }
                    DatePickerDialog(context, { _, year, month, day ->
                        asOfDate = LocalDate.of(year, month + 1, day).format(DateTimeFormatter.ISO_DATE)
                    }, date.year, date.monthValue - 1, date.dayOfMonth).show()
                })
                IconButton(onClick = { 
                    exportToLocalPath(context, balances.map { b ->
                        TransactionWithDetails(
                            transaction = com.openapps.fintrack.data.Transaction(date = asOfDate, time = "00:00", accountId = b.id, amount = b.balance, note = "Balance Export", categoryId = null),
                            categoryName = null,
                            categoryType = if (b.balance >= 0) "asset" else "liability",
                            accountName = b.name,
                            toAccountName = null
                        )
                    }, "CSV")
                }) {
                    Icon(Icons.Default.FileDownload, contentDescription = "Export")
                }
            }
            
            val assets = balances.filter { it.balance > 0 }
            val liabilities = balances.filter { it.balance < 0 }
            val assetTotal = assets.sumOf { it.balance }
            val liabilityTotal = liabilities.sumOf { it.balance }

            LazyColumn(modifier = Modifier.weight(1f).padding(horizontal = 16.dp)) {
                if (assets.isNotEmpty()) {
                    item { 
                        Text("Assets", style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold, modifier = Modifier.padding(vertical = 8.dp))
                    }
                    items(assets) { balance ->
                        AccountBalanceRow(balance, viewModel) { selectedAccountForDetail = balance }
                    }
                    item {
                        SubtotalRow("Sub-total Assets", assetTotal, viewModel, Color(0xFF4CAF50))
                    }
                }

                if (liabilities.isNotEmpty()) {
                    item { 
                        Text("Liabilities", style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold, modifier = Modifier.padding(vertical = 8.dp))
                    }
                    items(liabilities) { balance ->
                        AccountBalanceRow(balance, viewModel) { selectedAccountForDetail = balance }
                    }
                    item {
                        SubtotalRow("Sub-total Liabilities", liabilityTotal, viewModel, Color.Red)
                    }
                }
                
                item {
                    val netPosition = assetTotal + liabilityTotal
                    Surface(
                        color = MaterialTheme.colorScheme.primaryContainer, 
                        modifier = Modifier.fillMaxWidth().padding(vertical = 16.dp),
                        shape = MaterialTheme.shapes.medium
                    ) {
                        Row(modifier = Modifier.padding(16.dp), horizontalArrangement = Arrangement.SpaceBetween) {
                            Text("Net Position", style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold)
                            Text(viewModel.formatAmount(netPosition), style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold)
                        }
                    }
                }
            }
        }
    } else {
        AccountDetailView(viewModel, selectedAccountForDetail!!, onBack = { selectedAccountForDetail = null })
    }
}

@Composable
fun AccountBalanceRow(balance: AccountBalance, viewModel: ExpenseViewModel, onClick: () -> Unit) {
    Row(
        modifier = Modifier.fillMaxWidth().clickable { onClick() }.padding(vertical = 12.dp),
        horizontalArrangement = Arrangement.SpaceBetween
    ) {
        Text(balance.name)
        Text(viewModel.formatAmount(balance.balance), color = if (balance.balance >= 0) Color(0xFF4CAF50) else Color.Red)
    }
    Divider()
}

@Composable
fun SubtotalRow(label: String, total: Double, viewModel: ExpenseViewModel, color: Color) {
    Row(modifier = Modifier.fillMaxWidth().padding(vertical = 8.dp), horizontalArrangement = Arrangement.SpaceBetween) {
        Text(label, fontWeight = FontWeight.Bold)
        Text(viewModel.formatAmount(total), color = MaterialTheme.colorScheme.onSurface, fontWeight = FontWeight.Bold)
    }
}

@Composable
fun AccountDetailView(viewModel: ExpenseViewModel, account: AccountBalance, onBack: () -> Unit) {
    var month by remember { mutableStateOf(LocalDate.now()) }
    var startDate by remember { mutableStateOf(month.withDayOfMonth(1).format(DateTimeFormatter.ISO_DATE)) }
    var endDate by remember { mutableStateOf(month.with(TemporalAdjusters.lastDayOfMonth()).format(DateTimeFormatter.ISO_DATE)) }
    var showFilterDialog by remember { mutableStateOf(false) }
    val context = LocalContext.current
    
    val transactions by viewModel.getAccountTransactions(account.id, startDate, endDate).collectAsState(initial = emptyList())
    
    Column(modifier = Modifier.fillMaxSize()) {
        Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.padding(8.dp)) {
            IconButton(onClick = onBack) { Icon(Icons.Default.ArrowBack, "") }
            Text(account.name, style = MaterialTheme.typography.titleLarge, modifier = Modifier.weight(1f))
        }

        // Month Navigation
        Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp)) {
            IconButton(onClick = { 
                month = month.minusMonths(1)
                startDate = month.withDayOfMonth(1).format(DateTimeFormatter.ISO_DATE)
                endDate = month.with(TemporalAdjusters.lastDayOfMonth()).format(DateTimeFormatter.ISO_DATE)
            }) { Icon(Icons.Default.ChevronLeft, "") }
            
            Text(
                month.format(DateTimeFormatter.ofPattern("MMMM yyyy")), 
                modifier = Modifier.weight(1f).clickable { showFilterDialog = true }, 
                textAlign = androidx.compose.ui.text.style.TextAlign.Center
            )
            
            IconButton(onClick = { 
                month = month.plusMonths(1)
                startDate = month.withDayOfMonth(1).format(DateTimeFormatter.ISO_DATE)
                endDate = month.with(TemporalAdjusters.lastDayOfMonth()).format(DateTimeFormatter.ISO_DATE)
            }) { Icon(Icons.Default.ChevronRight, "") }

            IconButton(onClick = { showFilterDialog = true }) {
                Icon(Icons.Default.DateRange, contentDescription = "Filter")
            }

            IconButton(onClick = { 
                exportToLocalPath(context, transactions, "CSV")
            }) {
                Icon(Icons.Default.FileDownload, contentDescription = "Export")
            }
        }
        
        LazyColumn(modifier = Modifier.fillMaxSize().padding(horizontal = 16.dp)) {
            items(transactions) { detail ->
                Box(modifier = Modifier.clickable { viewModel.selectedTransactionDetail = detail }) {
                    TransactionRow(detail = detail, viewModel = viewModel, showTxnNumber = true)
                }
                Divider(modifier = Modifier.padding(vertical = 4.dp))
            }
        }
    }
    
    if (showFilterDialog) {
        DateRangeFilterDialog(onDismiss = { showFilterDialog = false }, onApply = { s, e -> startDate = s; endDate = e; showFilterDialog = false })
    }
}

@Composable
fun ExportView(viewModel: ExpenseViewModel) {
    var format by remember { mutableStateOf("CSV") }
    val transactions by viewModel.allTransactions.collectAsState(initial = emptyList())
    val context = LocalContext.current

    Column(modifier = Modifier.fillMaxSize().padding(16.dp), horizontalAlignment = Alignment.CenterHorizontally) {
        Text("Export Data", style = MaterialTheme.typography.titleLarge)
        Spacer(Modifier.height(16.dp))
        Row {
            RadioButton(selected = format == "CSV", onClick = { format = "CSV" })
            Text("CSV", modifier = Modifier.align(Alignment.CenterVertically))
            Spacer(Modifier.width(16.dp))
            RadioButton(selected = format == "Excel", onClick = { format = "Excel" })
            Text("Excel (XLSX)", modifier = Modifier.align(Alignment.CenterVertically))
        }
        Spacer(Modifier.height(32.dp))
        Button(onClick = { 
            exportToLocalPath(context, transactions, format)
        }, modifier = Modifier.fillMaxWidth()) {
            Icon(Icons.Default.Share, null)
            Spacer(Modifier.width(8.dp))
            Text("Export to Local Path")
        }
    }
}

fun exportToLocalPath(context: Context, data: List<TransactionWithDetails>, format: String) {
    val fileName = "transactions_${System.currentTimeMillis()}.${format.lowercase()}"
    val path = File(context.getExternalFilesDir(null), fileName)
    
    try {
        path.bufferedWriter().use { out ->
            if (format == "CSV") {
                out.write("TxnNum,Date,Time,Account,ToAccount,Category,Type,Amount,Note\n")
                data.forEach { d ->
                    val t = d.transaction
                    out.write("${t.transactionNumber ?: ""},${t.date},${t.time},${d.accountName},${d.toAccountName ?: ""},${d.categoryName ?: ""},${d.categoryType ?: "transfer"},${t.amount},\"${t.note ?: ""}\"\n")
                }
            } else {
                out.write("TxnNum\tDate\tTime\tAccount\tToAccount\tCategory\tType\tAmount\tNote\n")
                data.forEach { d ->
                    val t = d.transaction
                    out.write("${t.transactionNumber ?: ""}\t${t.date}\t${t.time}\t${d.accountName}\t${d.toAccountName ?: ""}\t${d.categoryName ?: ""}\t${d.categoryType ?: "transfer"}\t${t.amount}\t${t.note ?: ""}\n")
                }
            }
        }
        Toast.makeText(context, "Export Successful!\nSaved to: ${path.absolutePath}", Toast.LENGTH_LONG).show()
    } catch (e: Exception) {
        Toast.makeText(context, "Export Failed: ${e.message}", Toast.LENGTH_SHORT).show()
    }
}

@Composable
fun QrCodeImage(content: String, modifier: Modifier = Modifier) {
    val bitmap = remember(content) {
        try {
            val encoder = BarcodeEncoder()
            encoder.encodeBitmap(content, BarcodeFormat.QR_CODE, 512, 512)
        } catch (e: Exception) {
            null
        }
    }
    bitmap?.let {
        androidx.compose.foundation.Image(
            bitmap = it.asImageBitmap(),
            contentDescription = "QR Code",
            modifier = modifier
        )
    }
}

@OptIn(ExperimentalMaterial3Api::class, ExperimentalLayoutApi::class)
@Composable
fun DateRangeFilterDialog(onDismiss: () -> Unit, onApply: (String, String) -> Unit) {
    val context = LocalContext.current
    var start by remember { mutableStateOf(LocalDate.now().minusDays(7)) }
    var end by remember { mutableStateOf(LocalDate.now()) }
    
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("Filter by Date") },
        text = {
            Column {
                Row(modifier = Modifier.fillMaxWidth().clickable {
                    DatePickerDialog(context, { _, y, m, d -> start = LocalDate.of(y, m+1, d) }, start.year, start.monthValue - 1, start.dayOfMonth).show()
                }.padding(8.dp)) {
                    Text("From: ${start.format(DateTimeFormatter.ISO_DATE)}")
                }
                Row(modifier = Modifier.fillMaxWidth().clickable {
                    DatePickerDialog(context, { _, y, m, d -> end = LocalDate.of(y, m+1, d) }, end.year, end.monthValue - 1, end.dayOfMonth).show()
                }.padding(8.dp)) {
                    Text("To: ${end.format(DateTimeFormatter.ISO_DATE)}")
                }
                
                Spacer(Modifier.height(8.dp))
                Text("Shortcuts:", style = MaterialTheme.typography.labelSmall)
                val shortcuts = listOf(
                    "Today" to { start = LocalDate.now(); end = LocalDate.now() },
                    "Yesterday" to { start = LocalDate.now().minusDays(1); end = LocalDate.now().minusDays(1) },
                    "Last 7 Days" to { start = LocalDate.now().minusDays(7); end = LocalDate.now() },
                    "Last 2 Weeks" to { start = LocalDate.now().minusWeeks(2); end = LocalDate.now() },
                    "This Month" to { start = LocalDate.now().withDayOfMonth(1); end = LocalDate.now().with(TemporalAdjusters.lastDayOfMonth()) },
                    "Last Month" to { start = LocalDate.now().minusMonths(1).withDayOfMonth(1); end = LocalDate.now().minusMonths(1).with(TemporalAdjusters.lastDayOfMonth()) },
                    "Last 2 Months" to { start = LocalDate.now().minusMonths(2); end = LocalDate.now() },
                    "Last 6 Months" to { start = LocalDate.now().minusMonths(6); end = LocalDate.now() },
                    "This Year" to { start = LocalDate.now().with(TemporalAdjusters.firstDayOfYear()); end = LocalDate.now() }
                )
                
                androidx.compose.foundation.layout.FlowRow(modifier = Modifier.fillMaxWidth()) {
                    shortcuts.forEach { (label, action) ->
                        AssistChip(onClick = action, label = { Text(label) }, modifier = Modifier.padding(2.dp))
                    }
                }
            }
        },
        confirmButton = {
            Button(onClick = { onApply(start.format(DateTimeFormatter.ISO_DATE), end.format(DateTimeFormatter.ISO_DATE)) }) {
                Text("Apply")
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) { Text("Cancel") }
        }
    )
}

fun Context.findActivity(): Activity? {
    var context = this
    while (context is ContextWrapper) {
        if (context is Activity) return context
        context = context.baseContext
    }
    return null
}
