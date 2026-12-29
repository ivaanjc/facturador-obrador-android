package com.ivaanjc.facturadorobrador;

import android.app.Activity;
import android.app.AlertDialog;
import android.content.ClipData;
import android.content.ContentValues;
import android.content.Intent;
import android.content.SharedPreferences;
import android.database.Cursor;
import android.graphics.BitmapFactory;
import android.graphics.Color;
import android.net.Uri;
import android.os.Build;
import android.os.Bundle;
import android.os.Environment;
import android.os.Handler;
import android.os.Looper;
import android.provider.MediaStore;
import android.provider.OpenableColumns;
import android.text.Editable;
import android.text.InputType;
import android.text.TextWatcher;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.view.Window;
import android.widget.ArrayAdapter;
import android.widget.AutoCompleteTextView;
import android.widget.Button;
import android.widget.EditText;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;
import android.widget.Toast;

import org.json.JSONArray;
import org.json.JSONObject;

import java.io.BufferedReader;
import java.io.File;
import java.io.FileInputStream;
import java.io.InputStream;
import java.io.InputStreamReader;
import java.io.OutputStream;
import java.net.HttpURLConnection;
import java.net.URL;
import java.nio.charset.StandardCharsets;
import java.text.SimpleDateFormat;
import java.util.ArrayList;
import java.util.Calendar;
import java.util.Date;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Set;
import java.util.concurrent.Executors;

public final class MainActivity extends Activity {
    private static final String VERSION_ACTUAL = "1.1.0";
    private static final int REQUEST_IMPORT_JSON = 7001;
    private static final String EMISOR_DEFECTO =
            "Obrador Belis (Belen Contrera Tubio)\n" +
            "NIF: 28923218M\n" +
            "Nº Reg. Sanitario: 41930-00511\n" +
            "Domicilio: Avenida Aljarafe 43, Bormujos";

    private Ui ui;
    private JsonStore store;
    private List<Cliente> clientes = new ArrayList<>();
    private List<Producto> productos = new ArrayList<>();
    private final List<Item> itemsFactura = new ArrayList<>();
    private int ultimoNum;
    private int anioConfig;
    private boolean esFactura = true;
    // Sincronización del contador con el PC: una sola a la vez. Los
    // callbacks pendientes y las mutaciones del contador van siempre
    // en el hilo principal.
    private final java.util.concurrent.atomic.AtomicBoolean sincronizandoContador =
            new java.util.concurrent.atomic.AtomicBoolean(false);
    private final List<Runnable> callbacksContador = new ArrayList<>();
    private boolean generandoDocumento = false;

    private TextView lblNumDoc;
    private Button btnModoFactura;
    private Button btnModoTicket;
    private EditText txtEmisor;
    private AutoCompleteTextView comboClientes;
    private TextView lblClienteContacto;
    private AutoCompleteTextView comboProductos;
    private EditText entryCant;
    private EditText entryPrecio;
    private EditText entryIva;
    private LinearLayout frameItems;
    private TextView lblBase;
    private TextView lblIvaTotal;
    private TextView lblTotal;
    private Button btnGenerar;
    private View dataCard;
    private View headerView;
    private View bottomBarView;

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        ui = new Ui(this);
        store = new JsonStore(this);

        clientes = store.loadClientes();
        productos = store.loadProductos();
        int currentYear = Calendar.getInstance().get(Calendar.YEAR);
        int[] config = store.loadConfig(currentYear);
        ultimoNum = config[0];
        anioConfig = config[1];

        buildInterface();
        actualizarCombos(null, null);
        if (savedInstanceState != null) restoreState(savedInstanceState);
        updateModeButtons();
        refrescarTabla();

        if (store.lastWarning != null) {
            showMessage("Aviso de lectura", store.lastWarning);
            store.lastWarning = null;
        }
        programarColaPc();
        sincronizarContadorConPc();

    }

    @Override
    protected void onSaveInstanceState(Bundle outState) {
        super.onSaveInstanceState(outState);
        try {
            outState.putBoolean("esFactura", esFactura);
            outState.putString("emisor", txtEmisor.getText().toString());
            outState.putString("cliente", comboClientes.getText().toString());
            outState.putString("producto", comboProductos.getText().toString());
            outState.putString("cant", entryCant.getText().toString());
            outState.putString("precio", entryPrecio.getText().toString());
            outState.putString("iva", entryIva.getText().toString());
            JSONArray array = new JSONArray();
            for (Item item : itemsFactura) {
                JSONObject o = new JSONObject();
                o.put("desc", item.desc);
                o.put("cant", item.cant);
                o.put("precio", item.precio);
                o.put("iva", item.iva);
                array.put(o);
            }
            outState.putString("items", array.toString());
        } catch (Exception ignored) {
        }
    }

    private void restoreState(Bundle state) {
        esFactura = state.getBoolean("esFactura", true);
        txtEmisor.setText(state.getString("emisor", EMISOR_DEFECTO));
        comboClientes.setText(state.getString("cliente", ""), false);
        comboProductos.setText(state.getString("producto", ""), false);
        entryCant.setText(state.getString("cant", "1"));
        entryPrecio.setText(state.getString("precio", ""));
        entryIva.setText(state.getString("iva", ""));
        try {
            JSONArray array = new JSONArray(state.getString("items", "[]"));
            itemsFactura.clear();
            for (int i = 0; i < array.length(); i++) {
                JSONObject o = array.getJSONObject(i);
                itemsFactura.add(new Item(o.optString("desc"), o.optDouble("cant", 1),
                        o.optDouble("precio", 0), o.optInt("iva", 10)));
            }
        } catch (Exception ignored) {
        }
    }

    private String getNumFactura() {
        return String.format(Locale.US, "%d/%03d", anioConfig, ultimoNum + 1);
    }

    private void buildInterface() {
        Window window = getWindow();
        window.setStatusBarColor(ui.tealDark);
        window.setNavigationBarColor(ui.tealDark);

        LinearLayout root = ui.column();
        root.setBackgroundColor(ui.bg);
        headerView = buildHeader();
        root.addView(headerView, ui.matchWrap());

        ScrollView scroll = new ScrollView(this);
        scroll.setFillViewport(true);
        scroll.setBackgroundColor(ui.bg);
        LinearLayout content = ui.column();
        content.setPadding(0, ui.dp(8), 0, ui.dp(18));
        scroll.addView(content, new ScrollView.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));
        root.addView(scroll, new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, 0, 1));

        content.addView(buildEmissionCard());
        content.addView(buildClientCard());
        content.addView(buildProductCard());
        if (!datosYaImportados()) {
            dataCard = buildDataCard();
            content.addView(dataCard);
        }
        content.addView(buildItemsCard());
        content.addView(buildTotalsCard());

        bottomBarView = buildBottomBar();
        root.addView(bottomBarView, ui.matchWrap());
        setContentView(root);
        // Dejar sitio a la barra de estado y a la de navegación para que
        // ni el logo ni los botones queden debajo de ellas.
        root.setOnApplyWindowInsetsListener((view, insets) -> {
            headerView.setPadding(ui.dp(20), ui.dp(16) + insets.getSystemWindowInsetTop(),
                    ui.dp(16), ui.dp(18));
            bottomBarView.setPadding(ui.dp(14), ui.dp(10), ui.dp(14),
                    ui.dp(12) + insets.getSystemWindowInsetBottom());
            return insets;
        });
    }

    private View buildHeader() {
        LinearLayout header = ui.column();
        header.setBackground(ui.gradient(ui.tealDark, ui.teal, 0));
        header.setPadding(ui.dp(20), ui.dp(20), ui.dp(16), ui.dp(18));

        LinearLayout top = ui.row();
        ImageView logo = new ImageView(this);
        logo.setImageResource(R.drawable.logo);
        logo.setScaleType(ImageView.ScaleType.FIT_CENTER);
        logo.setBackground(ui.rounded(Color.WHITE, 16));
        logo.setPadding(ui.dp(6), ui.dp(6), ui.dp(6), ui.dp(6));
        logo.setContentDescription("Logo de Obrador Belis");
        LinearLayout.LayoutParams logoParams = new LinearLayout.LayoutParams(ui.dp(68), ui.dp(76));
        logoParams.rightMargin = ui.dp(14);
        top.addView(logo, logoParams);
        LinearLayout titles = ui.column();
        TextView title = ui.text("Obrador Belis", 27, Color.WHITE, true);
        TextView subtitle = ui.text("Facturación  ·  v" + VERSION_ACTUAL, 14,
                Color.rgb(214, 235, 233), false);
        titles.addView(title);
        titles.addView(subtitle);
        top.addView(titles, ui.weighted(1));

        header.addView(top);

        lblNumDoc = ui.text("", 14, Color.WHITE, true);
        lblNumDoc.setBackground(ui.rounded(Color.argb(55, 255, 255, 255), 20));
        lblNumDoc.setPadding(ui.dp(14), ui.dp(8), ui.dp(14), ui.dp(8));
        LinearLayout.LayoutParams chipParams = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        chipParams.topMargin = ui.dp(14);
        header.addView(lblNumDoc, chipParams);
        return header;
    }

    private View buildEmissionCard() {
        LinearLayout card = ui.card();
        card.addView(ui.sectionTitle("🧾  Opciones de emisión"));

        LinearLayout segmented = ui.row();
        segmented.setBackground(ui.rounded(ui.surfaceSoft, 16));
        segmented.setPadding(ui.dp(4), ui.dp(4), ui.dp(4), ui.dp(4));
        btnModoFactura = ui.button("Factura", ui.teal, Color.WHITE);
        btnModoTicket = ui.button("Ticket", Color.TRANSPARENT, ui.ink);
        btnModoFactura.setOnClickListener(v -> setMode(true));
        btnModoTicket.setOnClickListener(v -> setMode(false));
        segmented.addView(btnModoFactura, ui.weighted(1));
        segmented.addView(btnModoTicket, ui.weighted(1));
        card.addView(segmented, ui.matchWrap());

        card.addView(ui.label("Emisor"));
        txtEmisor = ui.input("Datos del emisor", InputType.TYPE_CLASS_TEXT | InputType.TYPE_TEXT_FLAG_MULTI_LINE);
        txtEmisor.setSingleLine(false);
        txtEmisor.setMinLines(4);
        txtEmisor.setGravity(Gravity.TOP);
        txtEmisor.setText(EMISOR_DEFECTO);
        card.addView(txtEmisor, ui.matchWrap());
        return card;
    }

    private View buildClientCard() {
        LinearLayout card = ui.card();
        card.addView(ui.sectionTitle("👤  Cliente"));
        LinearLayout row = ui.row();
        comboClientes = makeCombo("Cliente");
        row.addView(comboClientes, ui.weighted(1));
        Button manage = gearButton();
        manage.setContentDescription("Gestionar clientes");
        manage.setOnClickListener(v -> abrirGestionClientes());
        LinearLayout.LayoutParams params = new LinearLayout.LayoutParams(ui.dp(54), ui.dp(54));
        params.leftMargin = ui.dp(8);
        row.addView(manage, params);
        card.addView(row, ui.matchWrap());
        lblClienteContacto = ui.text("", 13, ui.muted, false);
        lblClienteContacto.setPadding(ui.dp(2), ui.dp(8), 0, 0);
        card.addView(lblClienteContacto, ui.matchWrap());
        comboClientes.setOnItemClickListener((parent, view, position, id) -> updateClienteContacto());
        comboClientes.addTextChangedListener(new TextWatcher() {
            @Override public void beforeTextChanged(CharSequence s, int start, int count, int after) {}
            @Override public void onTextChanged(CharSequence s, int start, int before, int count) {}
            @Override public void afterTextChanged(Editable s) { updateClienteContacto(); }
        });
        return card;
    }

    private View buildDataCard() {
        LinearLayout card = ui.card();
        card.addView(ui.sectionTitle("💾  Datos del PC"));
        TextView info = ui.text("Importa los archivos clientes.json y productos.json de la aplicación del ordenador. " +
                "También puedes incluir config.json para conservar el contador de facturas. " +
                "Puedes seleccionarlos todos a la vez y quedarán guardados en el móvil.", 14, ui.muted, false);
        card.addView(info, ui.matchWrap());
        Button importButton = ui.gradientButton("⬆️  Importar JSON del PC", ui.orange, Color.rgb(198, 92, 28));
        importButton.setOnClickListener(v -> abrirSelectorJson());
        ui.addWithTopMargin(card, importButton, 12);
        return card;
    }

    private View buildProductCard() {
        LinearLayout card = ui.card();
        card.addView(ui.sectionTitle("🥐  Añadir producto"));
        LinearLayout row = ui.row();
        comboProductos = makeCombo("Producto");
        comboProductos.setOnItemClickListener((parent, view, position, id) ->
                autoCompletarProducto(String.valueOf(parent.getItemAtPosition(position))));
        row.addView(comboProductos, ui.weighted(1));
        Button manage = gearButton();
        manage.setContentDescription("Gestionar productos");
        manage.setOnClickListener(v -> abrirGestionProductos());
        LinearLayout.LayoutParams params = new LinearLayout.LayoutParams(ui.dp(54), ui.dp(54));
        params.leftMargin = ui.dp(8);
        row.addView(manage, params);
        card.addView(row, ui.matchWrap());

        LinearLayout inputs = ui.row();
        inputs.setGravity(Gravity.TOP);
        entryCant = ui.decimalInput("1");
        entryCant.setText("1");
        entryCant.setGravity(Gravity.CENTER);
        entryPrecio = ui.decimalInput("0.00");
        entryPrecio.setGravity(Gravity.CENTER);
        entryIva = ui.input("10", InputType.TYPE_CLASS_NUMBER);
        entryIva.setGravity(Gravity.CENTER);
        inputs.addView(inputColumn("Cantidad", entryCant), ui.weighted(1));
        View gap1 = ui.spacer(1);
        inputs.addView(gap1, new LinearLayout.LayoutParams(ui.dp(8), 1));
        inputs.addView(inputColumn("Precio (€)", entryPrecio), ui.weighted(1.25f));
        View gap2 = ui.spacer(1);
        inputs.addView(gap2, new LinearLayout.LayoutParams(ui.dp(8), 1));
        inputs.addView(inputColumn("IVA %", entryIva), ui.weighted(0.85f));
        card.addView(inputs, ui.matchWrap());

        Button add = ui.gradientButton("+  Añadir a la lista", ui.teal, ui.tealDark);
        add.setOnClickListener(v -> agregarItem());
        ui.addWithTopMargin(card, add, 14);
        return card;
    }

    private View buildItemsCard() {
        LinearLayout card = ui.card();
        card.addView(ui.sectionTitle("🛒  Artículos del documento"));
        frameItems = ui.column();
        card.addView(frameItems, ui.matchWrap());
        return card;
    }

    private View buildTotalsCard() {
        LinearLayout card = ui.card();
        card.setBackground(ui.gradient(ui.tealDark, ui.teal, 20));
        lblBase = totalRow(card, "Base imponible", "0.00 €", false);
        lblIvaTotal = totalRow(card, "IVA", "0.00 €", false);
        View divider = new View(this);
        divider.setBackgroundColor(Color.argb(80, 255, 255, 255));
        LinearLayout.LayoutParams dividerParams = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ui.dp(1));
        dividerParams.setMargins(0, ui.dp(8), 0, ui.dp(8));
        card.addView(divider, dividerParams);
        lblTotal = totalRow(card, "Total", "0.00 €", true);
        return card;
    }

    private TextView totalRow(LinearLayout parent, String label, String value, boolean big) {
        LinearLayout row = ui.row();
        TextView left = ui.text(label, big ? 19 : 15, Color.WHITE, big);
        TextView right = ui.text(value, big ? 25 : 15, Color.WHITE, true);
        right.setGravity(Gravity.END);
        row.addView(left, ui.weighted(1));
        row.addView(right, ui.weighted(1));
        parent.addView(row, ui.matchWrap());
        return right;
    }

    private View buildBottomBar() {
        LinearLayout bar = ui.row();
        bar.setBackgroundColor(ui.surface);
        bar.setPadding(ui.dp(14), ui.dp(10), ui.dp(14), ui.dp(12));
        bar.setElevation(ui.dp(8));

        Button clear = ui.outlineButton("Limpiar");
        clear.setTextColor(ui.red);
        clear.setOnClickListener(v -> limpiarItems());
        bar.addView(clear, new LinearLayout.LayoutParams(ui.dp(104), ui.dp(56)));

        btnGenerar = ui.gradientButton("Generar PDF", ui.green, Color.rgb(27, 94, 32));
        btnGenerar.setTextSize(17);
        btnGenerar.setOnClickListener(v -> generarDocumento());
        LinearLayout.LayoutParams params = ui.weighted(1);
        params.leftMargin = ui.dp(10);
        params.height = ui.dp(56);
        bar.addView(btnGenerar, params);
        return bar;
    }

    private AutoCompleteTextView makeCombo(String hint) {
        AutoCompleteTextView combo = new AutoCompleteTextView(this);
        combo.setHint(hint);
        combo.setHintTextColor(ui.muted);
        combo.setTextColor(ui.ink);
        combo.setTextSize(16);
        combo.setSingleLine(true);
        combo.setThreshold(0);
        // Solo desplegable: no se puede escribir ni se abre el teclado.
        // Al pulsarlo se despliegan las opciones para elegir una.
        combo.setInputType(android.text.InputType.TYPE_NULL);
        combo.setKeyListener(null);
        combo.setFocusable(false);
        combo.setCursorVisible(false);
        combo.setBackground(ui.inputBackground());
        combo.setPadding(ui.dp(13), ui.dp(11), ui.dp(13), ui.dp(11));
        combo.setMinHeight(ui.dp(54));
        // Al tocar el campo se despliegan TODOS los clientes/productos,
        // sin filtrar por el texto que haya escrito (p. ej. "Cliente Mostrador").
        // El botón de la derecha (engranaje) es solo para añadir o modificar.
        combo.setOnClickListener(v -> mostrarTodos(combo));
        return combo;
    }

    private void mostrarTodos(AutoCompleteTextView combo) {
        if (combo.getAdapter() == null) return;
        ((ArrayAdapter<?>) combo.getAdapter()).getFilter().filter("", count -> combo.showDropDown());
    }

    private Button gearButton() {
        Button button = ui.button("⚙", ui.surfaceSoft, ui.teal);
        button.setTextSize(22);
        return button;
    }

    private LinearLayout inputColumn(String label, EditText input) {
        LinearLayout column = ui.column();
        column.addView(ui.label(label));
        column.addView(input, ui.matchWrap());
        return column;
    }

    private void setMode(boolean factura) {
        esFactura = factura;
        updateModeButtons();
    }

    private void updateModeButtons() {
        if (esFactura) {
            btnModoFactura.setBackground(ui.gradient(ui.teal, ui.tealDark, 13));
            btnModoFactura.setTextColor(Color.WHITE);
            btnModoTicket.setBackground(ui.rounded(Color.TRANSPARENT, 13));
            btnModoTicket.setTextColor(ui.ink);
            lblNumDoc.setText("Documento actual: " + getNumFactura());
        } else {
            btnModoTicket.setBackground(ui.gradient(ui.orange, Color.rgb(198, 92, 28), 13));
            btnModoTicket.setTextColor(Color.WHITE);
            btnModoFactura.setBackground(ui.rounded(Color.TRANSPARENT, 13));
            btnModoFactura.setTextColor(ui.ink);
            lblNumDoc.setText("Documento: TICKET (Auto)");
        }
    }

    private ArrayAdapter<String> comboAdapter(List<String> values) {
        return new ArrayAdapter<String>(this, android.R.layout.simple_dropdown_item_1line, values) {
            @Override
            public View getView(int position, View convertView, ViewGroup parent) {
                TextView view = (TextView) super.getView(position, convertView, parent);
                view.setTextColor(ui.ink);
                view.setBackgroundColor(ui.surface);
                view.setPadding(ui.dp(14), ui.dp(12), ui.dp(14), ui.dp(12));
                return view;
            }
        };
    }

    private void actualizarCombos(String preferredClient, String preferredProduct) {
        String currentClient = preferredClient != null ? preferredClient :
                comboClientes.getText().toString().trim();
        List<String> clientNames = new ArrayList<>();
        for (Cliente c : clientes) clientNames.add(c.nombre);
        comboClientes.setAdapter(comboAdapter(clientNames));
        if (clientNames.contains(currentClient)) {
            comboClientes.setText(currentClient, false);
        } else if (!clientNames.isEmpty()) {
            comboClientes.setText(clientNames.get(0), false);
        } else {
            comboClientes.setText("", false);
        }

        String currentProduct = preferredProduct != null ? preferredProduct :
                comboProductos.getText().toString().trim();
        List<String> productNames = new ArrayList<>();
        for (Producto p : productos) productNames.add(p.desc);
        comboProductos.setAdapter(comboAdapter(productNames));
        if (productNames.contains(currentProduct)) {
            comboProductos.setText(currentProduct, false);
            if (preferredProduct != null) autoCompletarProducto(currentProduct);
        } else if (!productNames.isEmpty()) {
            comboProductos.setText(productNames.get(0), false);
            autoCompletarProducto(productNames.get(0));
        } else {
            comboProductos.setText("", false);
        }
        updateClienteContacto();
    }

    private Cliente clienteSeleccionado() {
        String nombre = comboClientes == null ? "" : comboClientes.getText().toString().trim();
        for (Cliente cliente : clientes) {
            if (cliente.nombre.equals(nombre)) return cliente;
        }
        return null;
    }

    private void updateClienteContacto() {
        if (lblClienteContacto == null || comboClientes == null) return;
        Cliente cliente = clienteSeleccionado();
        if (cliente == null || (cliente.telefono.trim().isEmpty() && cliente.email.trim().isEmpty())) {
            lblClienteContacto.setText("Sin teléfono ni correo guardados para este cliente. Puedes añadirlos en ⚙.");
            return;
        }
        StringBuilder text = new StringBuilder();
        if (!cliente.telefono.trim().isEmpty()) text.append("📱 ").append(cliente.telefono.trim());
        if (!cliente.email.trim().isEmpty()) {
            if (text.length() > 0) text.append("   ");
            text.append("✉️ ").append(cliente.email.trim());
        }
        lblClienteContacto.setText(text.toString());
    }

    private void autoCompletarProducto(String desc) {
        for (Producto p : productos) {
            if (p.desc.equals(desc)) {
                entryPrecio.setText(String.valueOf(p.precio));
                entryIva.setText(String.valueOf(p.iva));
                return;
            }
        }
    }

    private void agregarItem() {
        try {
            String desc = comboProductos.getText().toString().trim();
            double cant = parseDouble(entryCant.getText().toString());
            double precio = parseDouble(entryPrecio.getText().toString());
            int iva = Integer.parseInt(entryIva.getText().toString().trim());
            if (desc.isEmpty() || cant <= 0 || precio < 0 || iva < 0) throw new NumberFormatException();

            Item existente = null;
            for (Item item : itemsFactura) {
                if (item.desc.equals(desc) && item.precio == precio && item.iva == iva) {
                    existente = item;
                    break;
                }
            }
            if (existente != null) existente.cant += cant;
            else itemsFactura.add(new Item(desc, cant, precio, iva));

            refrescarTabla();
            entryCant.setText("1");
            Toast.makeText(this, "Añadido: " + desc, Toast.LENGTH_SHORT).show();
        } catch (Exception e) {
            showMessage("Error", "Comprueba que la cantidad, el precio y el IVA sean números válidos.");
        }
    }

    private double parseDouble(String value) {
        return Double.parseDouble(value.trim().replace(',', '.'));
    }

    private void sumarItem(int idx) {
        if (idx < 0 || idx >= itemsFactura.size()) return;
        itemsFactura.get(idx).cant += 1.0;
        refrescarTabla();
    }

    private void restarItem(int idx) {
        if (idx < 0 || idx >= itemsFactura.size()) return;
        Item item = itemsFactura.get(idx);
        if (item.cant > 1) item.cant -= 1.0;
        else itemsFactura.remove(idx);
        refrescarTabla();
    }

    private void eliminarItem(int idx) {
        if (idx < 0 || idx >= itemsFactura.size()) return;
        itemsFactura.remove(idx);
        refrescarTabla();
    }

    private void limpiarItems() {
        itemsFactura.clear();
        refrescarTabla();
    }

    private void refrescarTabla() {
        frameItems.removeAllViews();
        double base = 0;
        double ivaTotal = 0;
        for (Item item : itemsFactura) {
            base += item.subtotal();
            ivaTotal += item.subtotal() * item.iva / 100.0;
        }

        if (itemsFactura.isEmpty()) {
            TextView empty = ui.text("🧺\nAún no hay artículos.\nElige un producto y añádelo a la lista.",
                    15, ui.muted, false);
            empty.setGravity(Gravity.CENTER);
            empty.setPadding(ui.dp(12), ui.dp(22), ui.dp(12), ui.dp(22));
            empty.setBackground(ui.rounded(ui.surfaceSoft, 16));
            frameItems.addView(empty, ui.matchWrap());
        }

        for (int i = 0; i < itemsFactura.size(); i++) {
            final int idx = i;
            Item item = itemsFactura.get(i);
            LinearLayout rowCard = ui.column();
            rowCard.setBackground(ui.rounded(ui.surfaceSoft, 16));
            rowCard.setPadding(ui.dp(13), ui.dp(11), ui.dp(13), ui.dp(11));
            LinearLayout.LayoutParams rowParams = ui.matchWrap();
            rowParams.bottomMargin = ui.dp(8);
            rowCard.setLayoutParams(rowParams);

            LinearLayout top = ui.row();
            TextView desc = ui.text(String.format(Locale.US, "%.1fx  %s", item.cant, item.desc),
                    16, ui.ink, true);
            desc.setOnClickListener(v -> sumarItem(idx));
            top.addView(desc, ui.weighted(1));
            TextView total = ui.text(money(item.total()), 16, ui.teal, true);
            top.addView(total);
            rowCard.addView(top, ui.matchWrap());

            TextView detail = ui.text(String.format(Locale.US, "%.2f € + %d%% IVA · Toca el nombre para sumar uno",
                    item.precio, item.iva), 12.5f, ui.muted, false);
            detail.setPadding(0, ui.dp(3), 0, ui.dp(8));
            rowCard.addView(detail, ui.matchWrap());

            LinearLayout controls = ui.row();
            Button minus = smallButton("−", ui.orange, Color.WHITE);
            minus.setOnClickListener(v -> restarItem(idx));
            controls.addView(minus, new LinearLayout.LayoutParams(ui.dp(46), ui.dp(42)));

            TextView qty = ui.text(String.format(Locale.US, "%.1f", item.cant), 15, ui.ink, true);
            qty.setGravity(Gravity.CENTER);
            controls.addView(qty, new LinearLayout.LayoutParams(ui.dp(52), ui.dp(42)));

            Button plus = smallButton("+", ui.green, Color.WHITE);
            plus.setOnClickListener(v -> sumarItem(idx));
            controls.addView(plus, new LinearLayout.LayoutParams(ui.dp(46), ui.dp(42)));

            View spacer = new View(this);
            controls.addView(spacer, ui.weighted(1));

            Button delete = smallButton("🗑", ui.red, Color.WHITE);
            delete.setContentDescription("Eliminar artículo");
            delete.setOnClickListener(v -> eliminarItem(idx));
            controls.addView(delete, new LinearLayout.LayoutParams(ui.dp(46), ui.dp(42)));
            rowCard.addView(controls, ui.matchWrap());
            frameItems.addView(rowCard);
        }

        lblBase.setText(money(base));
        lblIvaTotal.setText(money(ivaTotal));
        lblTotal.setText(money(base + ivaTotal));
    }

    private Button smallButton(String text, int background, int foreground) {
        Button button = ui.button(text, background, foreground);
        button.setTextSize(17);
        button.setMinHeight(ui.dp(42));
        button.setPadding(0, 0, 0, 0);
        return button;
    }

    private String money(double value) {
        return String.format(Locale.US, "%.2f €", value);
    }

    private AlertDialog showCustomDialog(LinearLayout content) {
        ScrollView scroll = new ScrollView(this);
        scroll.setBackground(ui.rounded(ui.surface, 24));
        content.setPadding(ui.dp(18), ui.dp(18), ui.dp(18), ui.dp(18));
        scroll.addView(content);
        AlertDialog dialog = new AlertDialog.Builder(this).setView(scroll).create();
        dialog.show();
        if (dialog.getWindow() != null) {
            dialog.getWindow().setBackgroundDrawable(ui.rounded(ui.surface, 24));
            dialog.getWindow().setLayout(
                    (int) (getResources().getDisplayMetrics().widthPixels * 0.94),
                    ViewGroup.LayoutParams.WRAP_CONTENT);
        }
        return dialog;
    }

    private LinearLayout dialogHeader(String title, AlertDialog[] holder) {
        LinearLayout header = ui.row();
        TextView text = ui.text(title, 21, ui.ink, true);
        header.addView(text, ui.weighted(1));
        Button close = ui.button("✕", ui.surfaceSoft, ui.ink);
        close.setContentDescription("Cerrar");
        close.setOnClickListener(v -> {
            if (holder[0] != null) holder[0].dismiss();
        });
        header.addView(close, new LinearLayout.LayoutParams(ui.dp(44), ui.dp(44)));
        return header;
    }

    private void abrirGestionClientes() {
        LinearLayout content = ui.column();
        AlertDialog[] holder = new AlertDialog[1];
        content.addView(dialogHeader("👤  Gestión de clientes", holder), ui.matchWrap());
        content.addView(ui.label("Clientes registrados"));

        LinearLayout list = ui.column();
        content.addView(list, ui.matchWrap());
        content.addView(ui.label("Datos del cliente"));

        EditText nombre = ui.input("Nombre / Razón social", InputType.TYPE_CLASS_TEXT);
        EditText nif = ui.input("NIF / CIF", InputType.TYPE_CLASS_TEXT);
        EditText domicilio = ui.input("Domicilio fiscal", InputType.TYPE_CLASS_TEXT);
        EditText telefono = ui.input("Teléfono / WhatsApp", InputType.TYPE_CLASS_PHONE);
        EditText email = ui.input("Correo electrónico", InputType.TYPE_TEXT_VARIATION_EMAIL_ADDRESS);
        content.addView(nombre, ui.matchWrap());
        ui.addWithTopMargin(content, nif, 8);
        ui.addWithTopMargin(content, domicilio, 8);
        ui.addWithTopMargin(content, telefono, 8);
        ui.addWithTopMargin(content, email, 8);

        int[] selected = {-1};
        Runnable[] refresh = new Runnable[1];
        Runnable clear = () -> {
            selected[0] = -1;
            nombre.setText("");
            nif.setText("");
            domicilio.setText("");
            telefono.setText("");
            email.setText("");
            refresh[0].run();
        };
        refresh[0] = () -> {
            list.removeAllViews();
            if (clientes.isEmpty()) {
                list.addView(ui.text("No hay clientes registrados.", 14, ui.muted, false));
            }
            for (int i = 0; i < clientes.size(); i++) {
                final int idx = i;
                Cliente cliente = clientes.get(i);
                Button item = ui.button(cliente.nombre.isEmpty() ? "Sin nombre" : cliente.nombre,
                        idx == selected[0] ? ui.teal : ui.surfaceSoft,
                        idx == selected[0] ? Color.WHITE : ui.ink);
                item.setGravity(Gravity.START | Gravity.CENTER_VERTICAL);
                item.setOnClickListener(v -> {
                    selected[0] = idx;
                    nombre.setText(cliente.nombre);
                    nif.setText(cliente.nif);
                    domicilio.setText(cliente.domicilio);
                    telefono.setText(cliente.telefono);
                    email.setText(cliente.email);
                    refresh[0].run();
                });
                LinearLayout.LayoutParams params = ui.matchWrap();
                params.bottomMargin = ui.dp(6);
                list.addView(item, params);
            }
        };
        refresh[0].run();

        Button save = ui.gradientButton("➕  Guardar / Actualizar", ui.teal, ui.tealDark);
        save.setOnClickListener(v -> {
            String name = nombre.getText().toString().trim();
            if (name.isEmpty()) {
                showMessage("Atención", "El nombre es obligatorio.");
                return;
            }
            Cliente data = new Cliente(name, nif.getText().toString().trim(),
                    domicilio.getText().toString().trim(), telefono.getText().toString().trim(),
                    email.getText().toString().trim());
            if (selected[0] >= 0 && selected[0] < clientes.size()) clientes.set(selected[0], data);
            else clientes.add(data);
            if (store.saveClientes(clientes)) {
                actualizarCombos(name, null);
                clear.run();
                Toast.makeText(this, "Cliente '" + name + "' guardado en clientes.json.",
                        Toast.LENGTH_LONG).show();
            } else {
                showMessage("Error al guardar", store.lastWarning == null ? "No se pudo guardar." : store.lastWarning);
            }
        });
        ui.addWithTopMargin(content, save, 14);

        Button delete = ui.button("🗑️  Eliminar seleccionado", ui.red, Color.WHITE);
        delete.setOnClickListener(v -> {
            if (selected[0] < 0 || selected[0] >= clientes.size()) {
                showMessage("Atención", "Selecciona un cliente de la lista.");
                return;
            }
            Cliente cliente = clientes.get(selected[0]);
            new AlertDialog.Builder(this)
                    .setTitle("Confirmar")
                    .setMessage("¿Eliminar al cliente '" + cliente.nombre + "'?")
                    .setNegativeButton("Cancelar", null)
                    .setPositiveButton("Eliminar", (d, which) -> {
                        clientes.remove(selected[0]);
                        store.saveClientes(clientes);
                        actualizarCombos(null, null);
                        clear.run();
                    })
                    .show();
        });
        ui.addWithTopMargin(content, delete, 8);

        Button clearButton = ui.outlineButton("Limpiar formulario");
        clearButton.setOnClickListener(v -> clear.run());
        ui.addWithTopMargin(content, clearButton, 8);

        holder[0] = showCustomDialog(content);
    }

    private void abrirGestionProductos() {
        LinearLayout content = ui.column();
        AlertDialog[] holder = new AlertDialog[1];
        content.addView(dialogHeader("🥐  Gestión de productos", holder), ui.matchWrap());
        content.addView(ui.label("Productos registrados"));

        LinearLayout list = ui.column();
        content.addView(list, ui.matchWrap());
        content.addView(ui.label("Datos del producto"));

        EditText desc = ui.input("Descripción / Nombre", InputType.TYPE_CLASS_TEXT);
        EditText precio = ui.decimalInput("Precio base (€)");
        EditText iva = ui.input("IVA % (ej.: 10 o 21)", InputType.TYPE_CLASS_NUMBER);
        content.addView(desc, ui.matchWrap());
        ui.addWithTopMargin(content, precio, 8);
        ui.addWithTopMargin(content, iva, 8);

        int[] selected = {-1};
        Runnable[] refresh = new Runnable[1];
        Runnable clear = () -> {
            selected[0] = -1;
            desc.setText("");
            precio.setText("");
            iva.setText("");
            refresh[0].run();
        };
        refresh[0] = () -> {
            list.removeAllViews();
            if (productos.isEmpty()) {
                list.addView(ui.text("No hay productos registrados.", 14, ui.muted, false));
            }
            for (int i = 0; i < productos.size(); i++) {
                final int idx = i;
                Producto producto = productos.get(i);
                String text = String.format(Locale.US, "%s (%.2f€ - %d%%)",
                        producto.desc, producto.precio, producto.iva);
                Button item = ui.button(text,
                        idx == selected[0] ? ui.teal : ui.surfaceSoft,
                        idx == selected[0] ? Color.WHITE : ui.ink);
                item.setGravity(Gravity.START | Gravity.CENTER_VERTICAL);
                item.setOnClickListener(v -> {
                    selected[0] = idx;
                    desc.setText(producto.desc);
                    precio.setText(String.valueOf(producto.precio));
                    iva.setText(String.valueOf(producto.iva));
                    refresh[0].run();
                });
                LinearLayout.LayoutParams params = ui.matchWrap();
                params.bottomMargin = ui.dp(6);
                list.addView(item, params);
            }
        };
        refresh[0].run();

        Button save = ui.gradientButton("➕  Guardar / Actualizar", ui.teal, ui.tealDark);
        save.setOnClickListener(v -> {
            try {
                String description = desc.getText().toString().trim();
                double price = parseDouble(precio.getText().toString());
                int tax = Integer.parseInt(iva.getText().toString().trim());
                if (description.isEmpty() || price < 0 || tax < 0) throw new NumberFormatException();
                Producto data = new Producto(description, price, tax);
                if (selected[0] >= 0 && selected[0] < productos.size()) productos.set(selected[0], data);
                else productos.add(data);
                if (store.saveProductos(productos)) {
                    actualizarCombos(null, description);
                    clear.run();
                    Toast.makeText(this, "Producto '" + description + "' guardado en productos.json.",
                            Toast.LENGTH_LONG).show();
                } else {
                    showMessage("Error al guardar", store.lastWarning == null ? "No se pudo guardar." : store.lastWarning);
                }
            } catch (Exception e) {
                showMessage("Error", "Comprueba que la descripción exista y que el precio e IVA sean válidos.");
            }
        });
        ui.addWithTopMargin(content, save, 14);

        Button delete = ui.button("🗑️  Eliminar seleccionado", ui.red, Color.WHITE);
        delete.setOnClickListener(v -> {
            if (selected[0] < 0 || selected[0] >= productos.size()) {
                showMessage("Atención", "Selecciona un producto de la lista.");
                return;
            }
            Producto producto = productos.get(selected[0]);
            new AlertDialog.Builder(this)
                    .setTitle("Confirmar")
                    .setMessage("¿Eliminar el producto '" + producto.desc + "'?")
                    .setNegativeButton("Cancelar", null)
                    .setPositiveButton("Eliminar", (d, which) -> {
                        productos.remove(selected[0]);
                        store.saveProductos(productos);
                        actualizarCombos(null, null);
                        clear.run();
                    })
                    .show();
        });
        ui.addWithTopMargin(content, delete, 8);

        Button clearButton = ui.outlineButton("Limpiar formulario");
        clearButton.setOnClickListener(v -> clear.run());
        ui.addWithTopMargin(content, clearButton, 8);

        holder[0] = showCustomDialog(content);
    }

    private void generarDocumento() {
        if (generandoDocumento) return;
        if (itemsFactura.isEmpty()) {
            showMessage("Atención", "Añade al menos un producto a la lista.");
            return;
        }
        if (!esFactura) {
            generarDocumentoReal();
            return;
        }
        // Factura: antes de generar, intentar ponerse al día con el PC
        // por si allí se emitió alguna factura. Es una espera corta y
        // nunca bloquea: si el puente no responde, se genera igual con
        // el contador del móvil, que es el maestro.
        generandoDocumento = true;
        btnGenerar.setEnabled(false);
        btnGenerar.setText("Sincronizando…");
        btnModoFactura.setEnabled(false);
        btnModoTicket.setEnabled(false);
        sincronizarContadorConPc(() -> {
            if (itemsFactura.isEmpty()) {
                generandoDocumento = false;
                btnGenerar.setEnabled(true);
                btnGenerar.setText("Generar PDF");
                btnModoFactura.setEnabled(true);
                btnModoTicket.setEnabled(true);
                return;
            }
            generarDocumentoReal();
        }, 2000, 2000);
    }

    private void generarDocumentoReal() {
        generandoDocumento = true;
        btnModoFactura.setEnabled(false);
        btnModoTicket.setEnabled(false);
        if (itemsFactura.isEmpty()) {
            generandoDocumento = false;
            btnGenerar.setEnabled(true);
            btnGenerar.setText("Generar PDF");
            btnModoFactura.setEnabled(true);
            btnModoTicket.setEnabled(true);
            showMessage("Atención", "Añade al menos un producto a la lista.");
            return;
        }

        int anioActual = Calendar.getInstance().get(Calendar.YEAR);
        if (anioConfig != anioActual) {
            anioConfig = anioActual;
            ultimoNum = 0;
            store.saveConfig(ultimoNum, anioConfig);
        }

        final boolean factura = esFactura;
        final String emisor = txtEmisor.getText().toString().trim();
        final String nombreCliente = comboClientes.getText().toString().trim();
        Cliente found = null;
        for (Cliente cliente : clientes) {
            if (cliente.nombre.equals(nombreCliente)) {
                found = cliente;
                break;
            }
        }
        final Cliente clienteObj = found != null ? found : new Cliente(nombreCliente, "", "");
        final int contadorActual = ultimoNum + 1;
        final String contadorStr = String.format(Locale.US, "%03d", contadorActual);
        final String nombreFormateado = formatClientForFile(nombreCliente);
        final String numDoc;
        if (factura) {
            numDoc = anioActual + "/" + contadorStr;
        } else {
            numDoc = new SimpleDateFormat("HHmmss", Locale.US).format(new Date());
        }
        // Nombre del PDF igual que en el PC:
        // Factura_<Cliente>_<dia>_<mes>_<año>.pdf (o Ticket_...), con
        // _2, _3... si ese cliente ya tiene uno ese día. El número de
        // factura dentro del documento no cambia.
        Calendar hoy = Calendar.getInstance();
        final String nombreBase = (factura ? "Factura_" : "Ticket_") + nombreFormateado
                + String.format(Locale.US, "_%02d_%02d_%04d",
                        hoy.get(Calendar.DAY_OF_MONTH),
                        hoy.get(Calendar.MONTH) + 1,
                        hoy.get(Calendar.YEAR));
        final List<Item> itemsCopy = new ArrayList<>(itemsFactura);

        btnGenerar.setEnabled(false);
        btnGenerar.setText("Generando…");
        Executors.newSingleThreadExecutor().execute(() -> {
            try {
                File dir = new File(getCacheDir(), "pdfs");
                if (!dir.exists()) dir.mkdirs();
                // Primer nombre libre: si ya hay uno de ese cliente hoy,
                // _2, luego _3, etc., sin sobrescribir ninguno.
                final String nombreSalida = nombreLibrePdf(nombreBase);
                android.graphics.Bitmap logo = BitmapFactory.decodeResource(getResources(), R.drawable.logo);
                // Descarga: mismo tamaño de siempre (80 x 220 mm), con el logo.
                File pdfFile = new File(dir, nombreSalida);
                new PdfGenerator().generate(pdfFile, factura, numDoc, emisor, clienteObj, itemsCopy, logo, false);
                saveToDownloads(pdfFile, nombreSalida);
                // Envío por WhatsApp/correo: folio A4 con el logo.
                String nombreA4 = nombreSalida.replace(".pdf", "_A4.pdf");
                File pdfA4 = new File(dir, nombreA4);
                new PdfGenerator().generate(pdfA4, factura, numDoc, emisor, clienteObj, itemsCopy, logo, true);
                Uri uri = PdfProvider.uriFor(nombreSalida);
                Uri uriA4 = PdfProvider.uriFor(nombreA4);
                double totalDocumento = 0;
                for (Item item : itemsCopy) totalDocumento += item.total();
                final double totalFinal = totalDocumento;
                runOnUiThread(() -> {
                    generandoDocumento = false;
                    btnGenerar.setEnabled(true);
                    btnGenerar.setText("Generar PDF");
                    btnModoFactura.setEnabled(true);
                    btnModoTicket.setEnabled(true);
                    if (factura) {
                        // Nunca hacia atrás: si durante la generación una
                        // sincronización adoptó un número mayor del PC,
                        // se conserva ese.
                        if (contadorActual > ultimoNum) ultimoNum = contadorActual;
                        store.saveConfig(ultimoNum, anioConfig);
                    }
                    limpiarItems();
                    updateModeButtons();
                    showPdfSuccess(nombreSalida, uri, uriA4, clienteObj, numDoc, totalFinal, factura, emisor, itemsCopy);
                    if (factura) sincronizarContadorConPc();
                });
            } catch (Exception e) {
                runOnUiThread(() -> {
                    generandoDocumento = false;
                    btnGenerar.setEnabled(true);
                    btnGenerar.setText("Generar PDF");
                    btnModoFactura.setEnabled(true);
                    btnModoTicket.setEnabled(true);
                    showMessage("Error", "No se pudo generar el PDF: " + e.getMessage());
                });
            }
        });
    }

    private String formatClientForFile(String nombreCliente) {
        String base = nombreCliente == null ? "" : nombreCliente.split("\\(")[0].trim();
        if (base.isEmpty()) base = "Cliente";
        String joined = String.join("_", base.trim().split("\\s+"));
        StringBuilder clean = new StringBuilder();
        for (int i = 0; i < joined.length(); i++) {
            char c = joined.charAt(i);
            if (Character.isLetterOrDigit(c) || c == '_' || c == '-') clean.append(c);
        }
        String result = clean.toString().trim();
        return result.isEmpty() ? "Cliente" : result;
    }

    // Primer nombre libre para el PDF: <base>.pdf, y si ya existe uno
    // de ese cliente ese día, <base>_2.pdf, <base>_3.pdf, etc.
    private String nombreLibrePdf(String nombreBase) {
        Set<String> existentes = nombresPdfExistentes();
        String candidato = nombreBase + ".pdf";
        int sufijo = 2;
        while (existentes.contains(candidato)) {
            candidato = nombreBase + "_" + sufijo + ".pdf";
            sufijo++;
        }
        return candidato;
    }

    // Nombres de PDF que ya existen y no hay que pisar: los guardados
    // en Descargas/Facturador Obrador, los generados en caché (un
    // diálogo de imprimir/enviar anterior puede seguir usándolos) y
    // los que esperan en la cola para el PC.
    private Set<String> nombresPdfExistentes() {
        Set<String> nombres = new HashSet<>();
        File cache = new File(getCacheDir(), "pdfs");
        File[] enCache = cache.listFiles();
        if (enCache != null) {
            for (File archivo : enCache) nombres.add(archivo.getName());
        }
        File[] enCola = carpetaCola().listFiles((dir, name) -> name.endsWith(".pdf"));
        if (enCola != null) {
            for (File archivo : enCola) {
                String nombre = archivo.getName();
                int sep = nombre.indexOf("__");
                nombres.add(sep >= 0 ? nombre.substring(sep + 2) : nombre);
            }
        }
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            try (Cursor cursor = getContentResolver().query(
                    MediaStore.Downloads.EXTERNAL_CONTENT_URI,
                    new String[]{MediaStore.Downloads.DISPLAY_NAME},
                    MediaStore.Downloads.RELATIVE_PATH + " LIKE ?",
                    new String[]{Environment.DIRECTORY_DOWNLOADS + "/Facturador Obrador%"},
                    null)) {
                if (cursor != null) {
                    while (cursor.moveToNext()) {
                        String nombre = cursor.getString(0);
                        if (nombre != null) nombres.add(nombre);
                    }
                }
            } catch (Exception ignored) {
                // Si MediaStore no responde, caché y cola ya protegen
                // los nombres generados en esta instalación.
            }
        } else {
            File downloads = getExternalFilesDir(Environment.DIRECTORY_DOWNLOADS);
            if (downloads == null) downloads = new File(getFilesDir(), "Descargas");
            File[] guardados = downloads.listFiles();
            if (guardados != null) {
                for (File archivo : guardados) nombres.add(archivo.getName());
            }
        }
        return nombres;
    }

    private void saveToDownloads(File pdfFile, String fileName) throws Exception {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            ContentValues values = new ContentValues();
            values.put(MediaStore.Downloads.DISPLAY_NAME, fileName);
            values.put(MediaStore.Downloads.MIME_TYPE, "application/pdf");
            values.put(MediaStore.Downloads.RELATIVE_PATH,
                    Environment.DIRECTORY_DOWNLOADS + "/Facturador Obrador");
            values.put(MediaStore.Downloads.IS_PENDING, 1);
            Uri uri = getContentResolver().insert(MediaStore.Downloads.EXTERNAL_CONTENT_URI, values);
            if (uri == null) throw new IllegalStateException("No se pudo crear el archivo en Descargas");
            try (InputStream in = new FileInputStream(pdfFile);
                 OutputStream out = getContentResolver().openOutputStream(uri)) {
                if (out == null) throw new IllegalStateException("No se pudo escribir en Descargas");
                copy(in, out);
            }
            values.clear();
            values.put(MediaStore.Downloads.IS_PENDING, 0);
            getContentResolver().update(uri, values, null, null);
        } else {
            File downloads = getExternalFilesDir(Environment.DIRECTORY_DOWNLOADS);
            if (downloads == null) downloads = new File(getFilesDir(), "Descargas");
            if (!downloads.exists()) downloads.mkdirs();
            File destination = new File(downloads, fileName);
            try (InputStream in = new FileInputStream(pdfFile);
                 OutputStream out = new java.io.FileOutputStream(destination)) {
                copy(in, out);
            }
        }
    }

    private void copy(InputStream in, OutputStream out) throws Exception {
        byte[] buffer = new byte[8192];
        int n;
        while ((n = in.read(buffer)) != -1) out.write(buffer, 0, n);
    }

    private void showPdfSuccess(String fileName, Uri uri, Uri uriA4, Cliente cliente, String numDoc,
                                double total, boolean factura, String emisor, List<Item> items) {
        LinearLayout content = ui.column();
        AlertDialog[] holder = new AlertDialog[1];
        TextView icon = ui.text("✅", 42, ui.green, false);
        icon.setGravity(Gravity.CENTER);
        content.addView(icon, ui.matchWrap());
        TextView title = ui.text("Documento generado", 22, ui.ink, true);
        title.setGravity(Gravity.CENTER);
        content.addView(title, ui.matchWrap());
        String destino = cliente == null || cliente.nombre.trim().isEmpty() ? "" :
                "\nPara: " + cliente.nombre.trim();
        TextView detail = ui.text(fileName + destino +
                        "\nTotal: " + money(total) +
                        "\nGuardado en Descargas/Facturador Obrador (80 mm)" +
                        "\nPor WhatsApp o correo se envía en folio A4",
                14, ui.muted, false);
        detail.setGravity(Gravity.CENTER);
        detail.setPadding(0, ui.dp(8), 0, ui.dp(14));
        content.addView(detail, ui.matchWrap());

        Button imprimir = ui.gradientButton("🖨️  Imprimir ticket", ui.orange, Color.rgb(198, 92, 28));
        imprimir.setOnClickListener(v -> {
            holder[0].dismiss();
            pedirIpEImprimir(factura, numDoc, emisor, cliente, items, fileName, 1);
        });
        content.addView(imprimir, ui.matchWrap());

        Button imprimirDos = ui.gradientButton("🖨️  Imprimir 2 copias", Color.rgb(198, 92, 28), Color.rgb(160, 66, 16));
        imprimirDos.setOnClickListener(v -> {
            holder[0].dismiss();
            pedirIpEImprimir(factura, numDoc, emisor, cliente, items, fileName, 2);
        });
        ui.addWithTopMargin(content, imprimirDos, 8);

        Button whatsapp = ui.gradientButton("💬  Enviar por WhatsApp", Color.rgb(37, 211, 102), Color.rgb(18, 140, 126));
        whatsapp.setOnClickListener(v -> {
            holder[0].dismiss();
            shareWhatsApp(uriA4, cliente, numDoc, total, factura, fileName);
        });
        ui.addWithTopMargin(content, whatsapp, 8);

        Button correo = ui.gradientButton("✉️  Enviar por correo", ui.teal, ui.tealDark);
        correo.setOnClickListener(v -> {
            holder[0].dismiss();
            shareEmail(uriA4, cliente, numDoc, total, factura, fileName);
        });
        ui.addWithTopMargin(content, correo, 8);

        LinearLayout row = ui.row();
        Button open = ui.outlineButton("Abrir PDF");
        open.setOnClickListener(v -> {
            holder[0].dismiss();
            openPdf(uri);
        });
        row.addView(open, ui.weighted(1));
        Button share = ui.outlineButton("Compartir");
        share.setOnClickListener(v -> {
            holder[0].dismiss();
            sharePdf(uri, fileName);
        });
        LinearLayout.LayoutParams shareParams = ui.weighted(1);
        shareParams.leftMargin = ui.dp(8);
        row.addView(share, shareParams);
        ui.addWithTopMargin(content, row, 8);

        Button close = ui.button("Cerrar", ui.surfaceSoft, ui.ink);
        close.setOnClickListener(v -> holder[0].dismiss());
        ui.addWithTopMargin(content, close, 8);

        holder[0] = showCustomDialog(content);
    }

    private void pedirIpEImprimir(boolean factura, String numDoc, String emisor,
                                  Cliente cliente, List<Item> items, String fileName, int copias) {
        SharedPreferences prefs = getSharedPreferences("facturador", MODE_PRIVATE);
        String ipGuardada = prefs.getString("ip_impresora", "");
        if (ipGuardada == null || ipGuardada.trim().isEmpty()) {
            mostrarDialogoIp(factura, numDoc, emisor, cliente, items, fileName, "", copias);
        } else {
            imprimirTicket(ipGuardada.trim(), factura, numDoc, emisor, cliente, items, fileName, copias);
        }
    }

    private void mostrarDialogoIp(boolean factura, String numDoc, String emisor,
                                  Cliente cliente, List<Item> items, String fileName, String ipActual,
                                  int copias) {
        mostrarDialogoIp(factura, numDoc, emisor, cliente, items, fileName, ipActual, copias, null);
    }

    private void mostrarDialogoIp(boolean factura, String numDoc, String emisor,
                                  Cliente cliente, List<Item> items, String fileName, String ipActual,
                                  int copias, String selloEnCola) {
        LinearLayout content = ui.column();
        TextView info = ui.text("Escribe la IP del ordenador que muestra la ventana del puente de impresora " +
                "(la de Tailscale, que empieza por 100., o la local si estás en el Wi-Fi de la tienda).",
                14, ui.muted, false);
        content.addView(info, ui.matchWrap());
        EditText campoIp = ui.input("192.168.1.50", InputType.TYPE_CLASS_TEXT);
        campoIp.setText(ipActual);
        ui.addWithTopMargin(content, campoIp, 12);
        AlertDialog[] holder = new AlertDialog[1];
        Button guardar = ui.gradientButton("Guardar e imprimir", ui.teal, ui.tealDark);
        guardar.setOnClickListener(v -> {
            String ip = campoIp.getText().toString().trim();
            if (ip.isEmpty()) {
                Toast.makeText(this, "Escribe la IP del ordenador", Toast.LENGTH_LONG).show();
                return;
            }
            getSharedPreferences("facturador", MODE_PRIVATE)
                    .edit().putString("ip_impresora", ip).apply();
            holder[0].dismiss();
            imprimirTicket(ip, factura, numDoc, emisor, cliente, items, fileName, copias, selloEnCola);
        });
        ui.addWithTopMargin(content, guardar, 14);
        Button cancelar = ui.button("Cancelar", ui.surfaceSoft, ui.ink);
        cancelar.setOnClickListener(v -> holder[0].dismiss());
        ui.addWithTopMargin(content, cancelar, 8);
        holder[0] = showCustomDialog(content);
    }

    private void imprimirTicket(String ip, boolean factura, String numDoc, String emisor,
                                Cliente cliente, List<Item> items, String fileName, int copias) {
        imprimirTicket(ip, factura, numDoc, emisor, cliente, items, fileName, copias, null);
    }

    private void imprimirTicket(String ip, boolean factura, String numDoc, String emisor,
                                Cliente cliente, List<Item> items, String fileName, int copias,
                                String selloEnCola) {
        Toast.makeText(this, copias == 2 ? "Enviando 2 copias a la impresora…"
                : "Enviando ticket a la impresora…", Toast.LENGTH_SHORT).show();
        Executors.newSingleThreadExecutor().execute(() -> {
            try {
                android.graphics.Bitmap logo = BitmapFactory.decodeResource(getResources(), R.drawable.logo);
                byte[] png = new TicketImage().renderPng(factura, numDoc, emisor, cliente, items, logo);
                int impresas = 0;
                try {
                for (int copia = 0; copia < copias; copia++) {
                    HttpURLConnection connection = (HttpURLConnection)
                            new URL("http://" + ip + ":8765/imprimir").openConnection();
                    connection.setConnectTimeout(6000);
                    connection.setReadTimeout(15000);
                    connection.setRequestMethod("POST");
                    connection.setDoOutput(true);
                    connection.setRequestProperty("Content-Type", "image/png");
                    connection.setFixedLengthStreamingMode(png.length);
                    try (OutputStream out = connection.getOutputStream()) {
                        out.write(png);
                    }
                    int codigo = connection.getResponseCode();
                    if (codigo != 200) throw new IllegalStateException("El puente respondió " + codigo);
                    impresas++;
                }
                } catch (Exception falloImpresion) {
                    // Sin puente (cerrado, PC apagado, sin conexión): la
                    // impresión y el PDF quedan en cola en el móvil y se
                    // hacen solos cuando el puente vuelva. Antes, si
                    // imprimir fallaba, no se encolaba nada y la factura
                    // no llegaba nunca al PC.
                    String sello = selloEnCola;
                    if (sello == null) {
                        sello = encolarImpresionParaPc(png, copias - impresas, fileName, cliente);
                    }
                    String selloFinal = sello;
                    int copiasRestantes = copias - impresas;
                    runOnUiThread(() -> new AlertDialog.Builder(this)
                            .setTitle("No se pudo imprimir")
                            .setMessage("No se ha podido conectar con el ordenador (" + ip + ").\n\n" +
                                    "La factura queda en cola en el móvil: cuando la ventana del " +
                                    "puente esté abierta otra vez, se imprimirá y se guardará " +
                                    "sola en el PC, en la carpeta del cliente.\n\n" +
                                    "Comprueba que el ordenador está encendido y que la ventana " +
                                    "del puente de impresora está abierta (se puede minimizar, " +
                                    "pero no cerrar).")
                            .setNegativeButton("Cerrar", null)
                            .setPositiveButton("Cambiar IP", (d, w) ->
                                    mostrarDialogoIp(factura, numDoc, emisor, cliente, items,
                                            fileName, ip, copiasRestantes, selloFinal))
                            .show());
                    return;
                }
                if (selloEnCola != null) borrarDeCola(selloEnCola, fileName);
                // Ademas de imprimir, guardar el PDF en el ordenador,
                // en Escritorio\Facturas guardadas, como hacia la app del PC.
                boolean guardado = guardarPdfEnPc(ip, fileName, cliente);
                if (!guardado) encolarParaPc(fileName, cliente);
                String impreso = copias == 2 ? "🖨️ 2 copias impresas" : "🖨️ Ticket impreso";
                runOnUiThread(() -> Toast.makeText(this,
                        guardado ? impreso + " y PDF guardado en el PC"
                                : impreso + " (PDF en cola para el PC)",
                        Toast.LENGTH_LONG).show());
            } catch (Exception e) {
                runOnUiThread(() -> new AlertDialog.Builder(this)
                        .setTitle("No se pudo imprimir")
                        .setMessage("No se ha podido conectar con el ordenador (" + ip + ").\n\n" +
                                "Comprueba que el ordenador está encendido, que la ventana del puente " +
                                "de impresora está abierta y que el móvil está en el Wi-Fi de la tienda.")
                        .setNegativeButton("Cerrar", null)
                        .setPositiveButton("Cambiar IP", (d, w) ->
                                mostrarDialogoIp(factura, numDoc, emisor, cliente, items, fileName, ip, copias))
                        .show());
            }
        });
    }

    private boolean guardarPdfEnPc(String ip, String fileName, Cliente cliente) {
        try {
            File pdf = new File(new File(getCacheDir(), "pdfs"), fileName);
            if (!pdf.exists()) return false;
            byte[] bytes = new byte[(int) pdf.length()];
            try (InputStream in = new FileInputStream(pdf)) {
                int leidos = 0;
                while (leidos < bytes.length) {
                    int n = in.read(bytes, leidos, bytes.length - leidos);
                    if (n == -1) break;
                    leidos += n;
                }
            }
            String nombre = java.net.URLEncoder.encode(fileName, "UTF-8");
            String nombreCliente = nombreCliente(cliente);
            if (nombreCliente.isEmpty()) nombreCliente = "Cliente Mostrador";
            nombre += "&cliente=" + java.net.URLEncoder.encode(nombreCliente, "UTF-8");
            HttpURLConnection connection = (HttpURLConnection)
                    new URL("http://" + ip + ":8765/guardar?nombre=" + nombre).openConnection();
            connection.setConnectTimeout(6000);
            connection.setReadTimeout(15000);
            connection.setRequestMethod("POST");
            connection.setDoOutput(true);
            connection.setRequestProperty("Content-Type", "application/pdf");
            connection.setFixedLengthStreamingMode(bytes.length);
            try (OutputStream out = connection.getOutputStream()) {
                out.write(bytes);
            }
            return connection.getResponseCode() == 200;
        } catch (Exception e) {
            return false;
        }
    }

    private void openPdf(Uri uri) {
        Intent intent = new Intent(Intent.ACTION_VIEW);
        intent.setDataAndType(uri, "application/pdf");
        intent.addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION);
        try {
            startActivity(intent);
        } catch (Exception e) {
            showMessage("PDF guardado", "No hay una aplicación instalada para abrir PDF, pero el archivo está en Descargas/Facturador Obrador.");
        }
    }

    private void sharePdf(Uri uri, String fileName) {
        Intent intent = new Intent(Intent.ACTION_SEND);
        intent.setType("application/pdf");
        intent.putExtra(Intent.EXTRA_STREAM, uri);
        intent.putExtra(Intent.EXTRA_SUBJECT, fileName);
        intent.addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION);
        startActivity(Intent.createChooser(intent, "Compartir PDF"));
    }

    private String nombreCliente(Cliente cliente) {
        return cliente == null || cliente.nombre.trim().isEmpty() ? "" : cliente.nombre.trim();
    }

    // WhatsApp: mensaje breve, con nombre, numero e importe en negrita (*...*).
    private String mensajeWhatsApp(Cliente cliente, String numDoc, double total, boolean factura) {
        String nombre = nombreCliente(cliente);
        String saludo = nombre.isEmpty() ? "Buenos días." : "Buenos días, *" + nombre + "*.";
        String tipo = factura ? "la factura n.º *" + numDoc + "*" : "el ticket *" + numDoc + "*";
        return saludo + " Le enviamos " + tipo + " de Obrador Belis por un total de *" +
                money(total) + "*. Muchas gracias por su confianza.";
    }

    // Correo: mensaje formal en texto plano.
    private String mensajeCorreo(Cliente cliente, String numDoc, double total, boolean factura) {
        String nombre = nombreCliente(cliente);
        String saludo = nombre.isEmpty() ? "Estimado/a cliente:" : "Estimado/a " + nombre + ":";
        String tipo = factura ? "la factura n.º " + numDoc : "el ticket " + numDoc;
        return saludo + "\n\n" +
                "Le adjuntamos " + tipo + " de Obrador Belis, por un importe total de " +
                money(total) + ".\n\n" +
                "Quedamos a su disposición para cualquier consulta.\n\n" +
                "Muchas gracias por su confianza.\n\n" +
                "Un cordial saludo,\nObrador Belis";
    }

    // Correo: mismo mensaje en HTML, con nombre, numero e importe en negrita.
    private String mensajeCorreoHtml(Cliente cliente, String numDoc, double total, boolean factura) {
        String nombre = nombreCliente(cliente);
        String saludo = nombre.isEmpty() ? "Estimado/a cliente:"
                : "Estimado/a <b>" + android.text.TextUtils.htmlEncode(nombre) + "</b>:";
        String tipo = factura ? "la factura n.º <b>" + numDoc + "</b>"
                : "el ticket <b>" + numDoc + "</b>";
        return saludo + "<br><br>" +
                "Le adjuntamos " + tipo + " de Obrador Belis, por un importe total de <b>" +
                money(total) + "</b>.<br><br>" +
                "Quedamos a su disposición para cualquier consulta.<br><br>" +
                "Muchas gracias por su confianza.<br><br>" +
                "Un cordial saludo,<br>Obrador Belis";
    }

    private String normalizePhone(String phone) {
        if (phone == null) return "";
        String digits = phone.replaceAll("[^0-9]", "");
        if (digits.startsWith("0034")) digits = digits.substring(2);
        if (digits.length() == 9 && (digits.startsWith("6") || digits.startsWith("7") || digits.startsWith("9"))) {
            digits = "34" + digits;
        }
        return digits;
    }

    // --- Sincronización del contador de facturas con el PC ---
    // El móvil es el maestro: factura con su contador aunque el PC no
    // responda. Cuando el puente responde, primero se lee su contador y
    // se fusiona sin ir nunca hacia atrás (año mayor gana; mismo año,
    // el máximo), por si en el PC se emitió alguna factura, y después
    // se le envía el contador resultante para que el PC se ponga al día.

    private void sincronizarContadorConPc() {
        sincronizarContadorConPc(null, 3000, 3000);
    }

    // Debe llamarse desde el hilo principal. alTerminar (si no es null)
    // se ejecuta siempre en el hilo principal, funcione o no la
    // sincronización; si ya hay una en marcha, espera a que acabe.
    private void sincronizarContadorConPc(Runnable alTerminar, int timeoutConexion, int timeoutLectura) {
        String ip = getSharedPreferences("facturador", MODE_PRIVATE)
                .getString("ip_impresora", "");
        if (ip == null || ip.trim().isEmpty()) {
            if (alTerminar != null) alTerminar.run();
            return;
        }
        if (!sincronizandoContador.compareAndSet(false, true)) {
            if (alTerminar != null) callbacksContador.add(alTerminar);
            return;
        }
        if (alTerminar != null) callbacksContador.add(alTerminar);
        String ipFinal = ip.trim();
        boolean[] avisoMostrado = {false};
        Executors.newSingleThreadExecutor().execute(() -> {
            int[] contadorPc;
            try {
                contadorPc = pedirContadorPc(ipFinal, timeoutConexion, timeoutLectura);
            } catch (Exception e) {
                runOnUiThread(this::finalizarSincronizacionContador);
                return;
            }
            runOnUiThread(() -> {
                if (fusionarContadorPc(contadorPc[1], contadorPc[0])) {
                    avisoMostrado[0] = true;
                    avisarContadorAdoptado();
                }
                int anioEnviar = anioConfig;
                int ultimoEnviar = ultimoNum;
                Executors.newSingleThreadExecutor().execute(() -> {
                    int[] guardado = null;
                    try {
                        guardado = enviarContadorPc(ipFinal, anioEnviar, ultimoEnviar,
                                timeoutConexion, timeoutLectura);
                    } catch (Exception ignored) {
                        // Sin conexión: el PC se pondrá al día en la
                        // siguiente sincronización.
                    }
                    int[] guardadoFinal = guardado;
                    runOnUiThread(() -> {
                        // Si el PC emitió algo entre la lectura y el
                        // envío, su respuesta puede ir por delante.
                        if (guardadoFinal != null
                                && fusionarContadorPc(guardadoFinal[1], guardadoFinal[0])
                                && !avisoMostrado[0]) {
                            avisarContadorAdoptado();
                        }
                        finalizarSincronizacionContador();
                    });
                });
            });
        });
    }

    // Hilo principal: libera la guarda y ejecuta los callbacks en espera.
    private void finalizarSincronizacionContador() {
        sincronizandoContador.set(false);
        List<Runnable> pendientes = new ArrayList<>(callbacksContador);
        callbacksContador.clear();
        for (Runnable pendiente : pendientes) pendiente.run();
    }

    // Hilo principal. Devuelve true si el móvil ha adoptado el contador
    // del PC por ir por delante. Nunca se va hacia atrás.
    private boolean fusionarContadorPc(int anioPc, int ultimoPc) {
        boolean adoptado = false;
        if (anioPc > anioConfig) {
            anioConfig = anioPc;
            ultimoNum = ultimoPc;
            adoptado = true;
        } else if (anioPc == anioConfig && ultimoPc > ultimoNum) {
            ultimoNum = ultimoPc;
            adoptado = true;
        }
        if (adoptado) {
            store.saveConfig(ultimoNum, anioConfig);
            updateModeButtons();
        }
        return adoptado;
    }

    private void avisarContadorAdoptado() {
        if (isFinishing()) return;
        Toast.makeText(this, "Contador actualizado desde el PC. Próxima factura: "
                + getNumFactura(), Toast.LENGTH_LONG).show();
    }

    // Devuelve {ultimo_num, anio} como JsonStore.loadConfig.
    private int[] pedirContadorPc(String ip, int timeoutConexion, int timeoutLectura) throws Exception {
        HttpURLConnection connection = (HttpURLConnection)
                new URL("http://" + ip + ":8765/contador").openConnection();
        try {
            connection.setConnectTimeout(timeoutConexion);
            connection.setReadTimeout(timeoutLectura);
            connection.setRequestMethod("GET");
            connection.setRequestProperty("Accept", "application/json");
            if (connection.getResponseCode() != 200) {
                throw new IllegalStateException("El puente respondió " + connection.getResponseCode());
            }
            return parsearContadorPc(leerCuerpo(connection));
        } finally {
            connection.disconnect();
        }
    }

    // Envía el contador del móvil; devuelve el guardado en el PC tras
    // fusionar, o null si la respuesta no trae contador válido.
    private int[] enviarContadorPc(String ip, int anio, int ultimoNumEnviar,
                                   int timeoutConexion, int timeoutLectura) throws Exception {
        HttpURLConnection connection = (HttpURLConnection) new URL(
                "http://" + ip + ":8765/contador?anio=" + anio + "&ultimo_num=" + ultimoNumEnviar)
                .openConnection();
        try {
            connection.setConnectTimeout(timeoutConexion);
            connection.setReadTimeout(timeoutLectura);
            connection.setRequestMethod("POST");
            connection.setRequestProperty("Accept", "application/json");
            connection.setDoOutput(true);
            connection.setFixedLengthStreamingMode(0);
            try (OutputStream out = connection.getOutputStream()) {
                out.flush();
            }
            if (connection.getResponseCode() != 200) {
                throw new IllegalStateException("El puente respondió " + connection.getResponseCode());
            }
            try {
                return parsearContadorPc(leerCuerpo(connection));
            } catch (Exception e) {
                return null;
            }
        } finally {
            connection.disconnect();
        }
    }

    private String leerCuerpo(HttpURLConnection connection) throws Exception {
        StringBuilder cuerpo = new StringBuilder();
        try (BufferedReader reader = new BufferedReader(
                new InputStreamReader(connection.getInputStream(), StandardCharsets.UTF_8))) {
            String linea;
            while ((linea = reader.readLine()) != null) cuerpo.append(linea);
        }
        return cuerpo.toString();
    }

    private int[] parsearContadorPc(String cuerpo) throws Exception {
        JSONObject o = new JSONObject(cuerpo);
        int anio = o.getInt("anio");
        int ultimo = o.getInt("ultimo_num");
        int anioActual = Calendar.getInstance().get(Calendar.YEAR);
        if (anio < 2000 || anio > anioActual || ultimo < 0 || ultimo > 999999) {
            throw new IllegalStateException("Contador del PC no válido");
        }
        return new int[]{ultimo, anio};
    }

    // Cola de PDF pendientes de guardar en el PC: si el puente no responde,
    // el PDF queda guardado en el movil y se pasa solo cuando haya conexion
    // (al abrir la app, cada minuto con la app abierta y al enviar/imprimir).
    private final android.os.Handler colaHandler = new android.os.Handler(android.os.Looper.getMainLooper());
    private final Runnable colaRunnable = new Runnable() {
        @Override public void run() {
            procesarColaPc();
            colaHandler.postDelayed(this, 60000);
        }
    };

    private void programarColaPc() {
        colaHandler.removeCallbacks(colaRunnable);
        colaHandler.postDelayed(colaRunnable, 3000);
    }

    private File carpetaCola() {
        File dir = new File(getFilesDir(), "cola_pc");
        if (!dir.exists()) dir.mkdirs();
        return dir;
    }

    private void guardarEnPcSiPuenteActivo(String fileName, Cliente cliente) {
        encolarParaPc(fileName, cliente);
        procesarColaPc();
    }

    private String encolarParaPc(String fileName, Cliente cliente) {
        try {
            File origen = new File(new File(getCacheDir(), "pdfs"), fileName);
            if (!origen.exists()) return null;
            String nombreCliente = nombreCliente(cliente);
            if (nombreCliente.isEmpty()) nombreCliente = "Cliente Mostrador";
            String sello = String.valueOf(System.currentTimeMillis());
            File destino = new File(carpetaCola(), sello + "__" + fileName);
            try (InputStream in = new FileInputStream(origen);
                 OutputStream out = new java.io.FileOutputStream(destino)) {
                copy(in, out);
            }
            File meta = new File(carpetaCola(), sello + ".cliente");
            try (OutputStream out = new java.io.FileOutputStream(meta)) {
                out.write(nombreCliente.getBytes(StandardCharsets.UTF_8));
            }
            return sello;
        } catch (Exception ignored) {
            return null;
        }
    }

    // Encola también la impresión (imagen del ticket y copias que
    // faltan) junto al PDF, para imprimirlo cuando el puente vuelva.
    private String encolarImpresionParaPc(byte[] png, int copias, String fileName, Cliente cliente) {
        String sello = encolarParaPc(fileName, cliente);
        if (sello == null) return null;
        try {
            java.nio.file.Files.write(new File(carpetaCola(), sello + ".png").toPath(), png);
            java.nio.file.Files.write(new File(carpetaCola(), sello + ".copias").toPath(),
                    String.valueOf(Math.max(1, copias)).getBytes(StandardCharsets.UTF_8));
        } catch (Exception ignored) {
        }
        return sello;
    }

    private void borrarDeCola(String sello, String fileName) {
        new File(carpetaCola(), sello + "__" + fileName).delete();
        new File(carpetaCola(), sello + ".cliente").delete();
        new File(carpetaCola(), sello + ".png").delete();
        new File(carpetaCola(), sello + ".copias").delete();
    }

    private boolean imprimirPngEnPuente(String ip, File pngFile, int copias) {
        try {
            byte[] png = java.nio.file.Files.readAllBytes(pngFile.toPath());
            for (int copia = 0; copia < copias; copia++) {
                HttpURLConnection connection = (HttpURLConnection)
                        new URL("http://" + ip + ":8765/imprimir").openConnection();
                connection.setConnectTimeout(6000);
                connection.setReadTimeout(15000);
                connection.setRequestMethod("POST");
                connection.setDoOutput(true);
                connection.setRequestProperty("Content-Type", "image/png");
                connection.setFixedLengthStreamingMode(png.length);
                try (OutputStream out = connection.getOutputStream()) {
                    out.write(png);
                }
                if (connection.getResponseCode() != 200) return false;
            }
            return true;
        } catch (Exception e) {
            return false;
        }
    }

    private void procesarColaPc() {
        sincronizarContadorConPc();
        String ip = getSharedPreferences("facturador", MODE_PRIVATE)
                .getString("ip_impresora", "");
        if (ip == null || ip.trim().isEmpty()) return;
        String ipFinal = ip.trim();
        Executors.newSingleThreadExecutor().execute(() -> {
            File[] archivos = carpetaCola().listFiles((dir, name) -> name.endsWith(".pdf"));
            if (archivos == null || archivos.length == 0) return;
            java.util.Arrays.sort(archivos);
            int enviados = 0;
            for (File archivo : archivos) {
                String nombre = archivo.getName();
                int sep = nombre.indexOf("__");
                if (sep < 0) continue;
                String sello = nombre.substring(0, sep);
                String fileName = nombre.substring(sep + 2);
                String clienteNombre = "Cliente Mostrador";
                File meta = new File(carpetaCola(), sello + ".cliente");
                try {
                    if (meta.exists()) {
                        clienteNombre = new String(java.nio.file.Files.readAllBytes(meta.toPath()),
                                StandardCharsets.UTF_8).trim();
                    }
                } catch (Exception ignored) {
                }
                File pngCola = new File(carpetaCola(), sello + ".png");
                File copiasCola = new File(carpetaCola(), sello + ".copias");
                if (pngCola.exists()) {
                    int copias = 1;
                    try {
                        copias = Integer.parseInt(new String(
                                java.nio.file.Files.readAllBytes(copiasCola.toPath()),
                                StandardCharsets.UTF_8).trim());
                    } catch (Exception ignored) {
                    }
                    if (!imprimirPngEnPuente(ipFinal, pngCola, copias)) {
                        break; // Sin conexion: se reintenta luego.
                    }
                    // Impreso: borrar la imagen para no reimprimir si
                    // luego falla solo el guardado del PDF.
                    pngCola.delete();
                    copiasCola.delete();
                }
                if (enviarPdfAlPc(ipFinal, archivo, fileName, clienteNombre)) {
                    archivo.delete();
                    meta.delete();
                    enviados++;
                } else {
                    break; // Sin conexion: se reintenta luego.
                }
            }
            if (enviados > 0) {
                int total = enviados;
                runOnUiThread(() -> Toast.makeText(this,
                        total == 1 ? "PDF guardado en el PC, en la carpeta del cliente"
                                : total + " PDF guardados en el PC, en las carpetas de los clientes",
                        Toast.LENGTH_SHORT).show());
            }
        });
    }

    private boolean enviarPdfAlPc(String ip, File pdf, String fileName, String clienteNombre) {
        try {
            byte[] bytes = java.nio.file.Files.readAllBytes(pdf.toPath());
            String nombre = java.net.URLEncoder.encode(fileName, "UTF-8") +
                    "&cliente=" + java.net.URLEncoder.encode(clienteNombre, "UTF-8");
            HttpURLConnection connection = (HttpURLConnection)
                    new URL("http://" + ip + ":8765/guardar?nombre=" + nombre).openConnection();
            connection.setConnectTimeout(4000);
            connection.setReadTimeout(10000);
            connection.setRequestMethod("POST");
            connection.setDoOutput(true);
            connection.setRequestProperty("Content-Type", "application/pdf");
            connection.setFixedLengthStreamingMode(bytes.length);
            try (OutputStream out = connection.getOutputStream()) {
                out.write(bytes);
            }
            return connection.getResponseCode() == 200;
        } catch (Exception e) {
            return false;
        }
    }

    private void shareWhatsApp(Uri uri, Cliente cliente, String numDoc, double total, boolean factura, String fileName) {
        guardarEnPcSiPuenteActivo(fileName, cliente);
        enviarPdfWhatsApp(uri, cliente);
    }

    private void enviarPdfWhatsApp(Uri uri, Cliente cliente) {
        Intent intent = new Intent(Intent.ACTION_SEND);
        intent.setType("application/pdf");
        intent.putExtra(Intent.EXTRA_STREAM, uri);
        intent.setClipData(android.content.ClipData.newRawUri("", uri));
        intent.addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION);
        String phone = normalizePhone(cliente == null ? "" : cliente.telefono);
        if (!phone.isEmpty()) intent.putExtra("jid", phone + "@s.whatsapp.net");
        intent.setPackage("com.whatsapp");
        try {
            startActivity(intent);
        } catch (Exception e) {
            try {
                intent.setPackage("com.whatsapp.w4b");
                startActivity(intent);
            } catch (Exception e2) {
                showMessage("WhatsApp no disponible",
                        "No se ha encontrado WhatsApp en este móvil. Puedes usar Compartir para enviar el PDF por otra aplicación.");
            }
        }
    }

    private void shareEmail(Uri uri, Cliente cliente, String numDoc, double total, boolean factura, String fileName) {
        guardarEnPcSiPuenteActivo(fileName, cliente);
        Intent intent = new Intent(Intent.ACTION_SEND);
        intent.setType("application/pdf");
        String email = cliente == null ? "" : cliente.email.trim();
        if (!email.isEmpty()) intent.putExtra(Intent.EXTRA_EMAIL, new String[]{email});
        intent.putExtra(Intent.EXTRA_SUBJECT,
                (factura ? "Factura " : "Ticket ") + numDoc + " - Obrador Belis");
        intent.putExtra(Intent.EXTRA_TEXT, mensajeCorreo(cliente, numDoc, total, factura));
        intent.putExtra(Intent.EXTRA_HTML_TEXT, mensajeCorreoHtml(cliente, numDoc, total, factura));
        intent.putExtra(Intent.EXTRA_STREAM, uri);
        intent.addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION);
        startActivity(Intent.createChooser(intent, "Enviar por correo"));
    }

    private void abrirSelectorJson() {
        Intent intent = new Intent(Intent.ACTION_OPEN_DOCUMENT);
        intent.addCategory(Intent.CATEGORY_OPENABLE);
        intent.setType("*/*");
        intent.putExtra(Intent.EXTRA_ALLOW_MULTIPLE, true);
        intent.putExtra(Intent.EXTRA_MIME_TYPES, new String[]{"application/json", "text/plain", "*/*"});
        try {
            startActivityForResult(intent, REQUEST_IMPORT_JSON);
        } catch (Exception e) {
            showMessage("Importar JSON", "No se ha podido abrir el selector de archivos.");
        }
    }

    @Override
    protected void onActivityResult(int requestCode, int resultCode, Intent data) {
        super.onActivityResult(requestCode, resultCode, data);
        if (requestCode != REQUEST_IMPORT_JSON || resultCode != RESULT_OK || data == null) return;
        List<Uri> uris = new ArrayList<>();
        ClipData clip = data.getClipData();
        if (clip != null) {
            for (int i = 0; i < clip.getItemCount(); i++) {
                Uri uri = clip.getItemAt(i).getUri();
                if (uri != null) uris.add(uri);
            }
        }
        if (uris.isEmpty() && data.getData() != null) uris.add(data.getData());
        if (uris.isEmpty()) {
            showMessage("Importar JSON", "No se ha seleccionado ningún archivo.");
            return;
        }
        procesarImportacionJson(uris);
    }

    private String displayName(Uri uri) {
        try (Cursor cursor = getContentResolver().query(uri,
                new String[]{OpenableColumns.DISPLAY_NAME}, null, null, null)) {
            if (cursor != null && cursor.moveToFirst()) {
                String name = cursor.getString(0);
                if (name != null) return name;
            }
        } catch (Exception ignored) {
        }
        String segment = uri.getLastPathSegment();
        return segment == null ? "" : segment;
    }

    private String readUriText(Uri uri) throws Exception {
        try (InputStream in = getContentResolver().openInputStream(uri);
             java.io.ByteArrayOutputStream buffer = new java.io.ByteArrayOutputStream()) {
            if (in == null) throw new IllegalStateException("No se pudo abrir el archivo");
            byte[] chunk = new byte[8192];
            int n;
            while ((n = in.read(chunk)) != -1) buffer.write(chunk, 0, n);
            return new String(buffer.toByteArray(), StandardCharsets.UTF_8).trim();
        }
    }

    private void procesarImportacionJson(List<Uri> uris) {
        List<Cliente> importedClientes = null;
        List<Producto> importedProductos = null;
        int[] importedConfig = null;
        List<String> errores = new ArrayList<>();

        for (Uri uri : uris) {
            String name = displayName(uri);
            String lower = name.toLowerCase(Locale.US);
            try {
                String content = readUriText(uri);
                if (content.isEmpty()) throw new IllegalArgumentException("archivo vacío");
                if (lower.contains("config")) {
                    JSONObject o = new JSONObject(content);
                    importedConfig = new int[]{o.optInt("ultimo_num", 0),
                            o.optInt("anio", Calendar.getInstance().get(Calendar.YEAR))};
                } else if (lower.contains("cliente")) {
                    importedClientes = parseClientes(new JSONArray(content));
                } else if (lower.contains("producto")) {
                    importedProductos = parseProductos(new JSONArray(content));
                } else if (content.startsWith("{")) {
                    JSONObject o = new JSONObject(content);
                    if (o.has("ultimo_num") || o.has("anio")) {
                        importedConfig = new int[]{o.optInt("ultimo_num", 0),
                                o.optInt("anio", Calendar.getInstance().get(Calendar.YEAR))};
                    } else {
                        throw new IllegalArgumentException("no se reconoce el tipo de archivo");
                    }
                } else {
                    JSONArray array = new JSONArray(content);
                    if (array.length() > 0) {
                        JSONObject first = array.getJSONObject(0);
                        if (first.has("nombre") || first.has("nif") || first.has("domicilio")) {
                            importedClientes = parseClientes(array);
                        } else if (first.has("desc") || first.has("descripcion") || first.has("precio")) {
                            importedProductos = parseProductos(array);
                        } else {
                            throw new IllegalArgumentException("no se reconoce el tipo de archivo");
                        }
                    } else if (lower.contains("cliente")) {
                        importedClientes = new ArrayList<>();
                    } else if (lower.contains("producto")) {
                        importedProductos = new ArrayList<>();
                    } else {
                        throw new IllegalArgumentException("archivo vacío o no reconocido");
                    }
                }
            } catch (Exception e) {
                errores.add(name + ": " + e.getMessage());
            }
        }

        if (importedClientes == null && importedProductos == null && importedConfig == null) {
            showMessage("Importar JSON", "No se ha podido importar ningún archivo.\n\n" +
                    String.join("\n", errores));
            return;
        }

        StringBuilder resumen = new StringBuilder("Se han leído estos datos del PC:\n");
        if (importedClientes != null) resumen.append("\n• Clientes: ").append(importedClientes.size());
        if (importedProductos != null) resumen.append("\n• Productos/tartas: ").append(importedProductos.size());
        if (importedConfig != null) resumen.append("\n• Contador: última factura ")
                .append(importedConfig[1]).append("/").append(String.format(Locale.US, "%03d", importedConfig[0]));
        if (!errores.isEmpty()) resumen.append("\n\nAvisos:\n").append(String.join("\n", errores));
        resumen.append("\n\nSustituir deja en el móvil solo los datos del PC. Fusionar conserva los actuales y actualiza los que coincidan por nombre.");

        final List<Cliente> clientesFinal = importedClientes;
        final List<Producto> productosFinal = importedProductos;
        final int[] configFinal = importedConfig;
        new AlertDialog.Builder(this)
                .setTitle("Importar datos del PC")
                .setMessage(resumen.toString())
                .setNegativeButton("Cancelar", null)
                .setNeutralButton("Fusionar", (d, which) ->
                        aplicarImportacion(clientesFinal, productosFinal, configFinal, false))
                .setPositiveButton("Sustituir", (d, which) ->
                        aplicarImportacion(clientesFinal, productosFinal, configFinal, true))
                .show();
    }

    private List<Cliente> parseClientes(JSONArray array) throws Exception {
        List<Cliente> result = new ArrayList<>();
        for (int i = 0; i < array.length(); i++) {
            JSONObject o = array.getJSONObject(i);
            String nombre = o.optString("nombre", "").trim();
            if (nombre.isEmpty()) continue;
            result.add(new Cliente(nombre, o.optString("nif", ""), o.optString("domicilio", ""),
                    JsonStore.firstNonEmpty(o, "telefono", "teléfono", "movil", "móvil", "phone"),
                    JsonStore.firstNonEmpty(o, "email", "correo", "correo_electronico", "correo_electrónico")));
        }
        return result;
    }

    private List<Producto> parseProductos(JSONArray array) throws Exception {
        List<Producto> result = new ArrayList<>();
        for (int i = 0; i < array.length(); i++) {
            JSONObject o = array.getJSONObject(i);
            String desc = JsonStore.firstNonEmpty(o, "desc", "descripcion", "descripción", "nombre");
            if (desc.isEmpty()) continue;
            result.add(new Producto(desc, o.optDouble("precio", 0), o.optInt("iva", 10)));
        }
        return result;
    }

    private void aplicarImportacion(List<Cliente> importedClientes, List<Producto> importedProductos,
                                    int[] importedConfig, boolean sustituir) {
        String clienteActual = comboClientes.getText().toString().trim();
        String productoActual = comboProductos.getText().toString().trim();

        if (importedClientes != null) {
            if (sustituir) {
                clientes = new ArrayList<>(importedClientes);
            } else {
                for (Cliente nuevo : importedClientes) {
                    int index = -1;
                    for (int i = 0; i < clientes.size(); i++) {
                        if (clientes.get(i).nombre.equalsIgnoreCase(nuevo.nombre)) { index = i; break; }
                    }
                    if (index >= 0) clientes.set(index, nuevo);
                    else clientes.add(nuevo);
                }
            }
            store.saveClientes(clientes);
        }

        if (importedProductos != null) {
            if (sustituir) {
                productos = new ArrayList<>(importedProductos);
            } else {
                for (Producto nuevo : importedProductos) {
                    int index = -1;
                    for (int i = 0; i < productos.size(); i++) {
                        if (productos.get(i).desc.equalsIgnoreCase(nuevo.desc)) { index = i; break; }
                    }
                    if (index >= 0) productos.set(index, nuevo);
                    else productos.add(nuevo);
                }
            }
            store.saveProductos(productos);
        }

        if (importedConfig != null) {
            int currentYear = Calendar.getInstance().get(Calendar.YEAR);
            if (importedConfig[1] == currentYear) {
                ultimoNum = importedConfig[0];
                anioConfig = importedConfig[1];
            } else {
                ultimoNum = 0;
                anioConfig = currentYear;
            }
            store.saveConfig(ultimoNum, anioConfig);
        }

        actualizarCombos(clienteActual, productoActual);
        updateModeButtons();
        marcarDatosImportados();
        Toast.makeText(this, "Datos del PC guardados en el móvil", Toast.LENGTH_LONG).show();
        sincronizarContadorConPc();
    }

    private boolean datosYaImportados() {
        SharedPreferences prefs = getSharedPreferences("facturador", MODE_PRIVATE);
        if (prefs.getBoolean("datos_importados", false)) return true;
        // Quien ya importó con una versión anterior tiene más datos que los de
        // ejemplo de una instalación nueva (1 cliente y 3 productos).
        boolean pareceImportado = clientes.size() > 1 || productos.size() > 3;
        if (pareceImportado) {
            prefs.edit().putBoolean("datos_importados", true).apply();
        }
        return pareceImportado;
    }

    private void marcarDatosImportados() {
        getSharedPreferences("facturador", MODE_PRIVATE)
                .edit().putBoolean("datos_importados", true).apply();
        if (dataCard != null && dataCard.getParent() instanceof ViewGroup) {
            ((ViewGroup) dataCard.getParent()).removeView(dataCard);
            dataCard = null;
        }
    }

    private void showMessage(String title, String message) {
        new AlertDialog.Builder(this)
                .setTitle(title)
                .setMessage(message)
                .setPositiveButton("Aceptar", null)
                .show();
    }
}
