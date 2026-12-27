package com.ivaanjc.facturadorobrador;

import android.content.Context;

import org.json.JSONArray;
import org.json.JSONObject;

import java.io.File;
import java.io.FileInputStream;
import java.io.FileOutputStream;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.List;

final class Cliente {
    String nombre;
    String nif;
    String domicilio;
    String telefono;
    String email;

    Cliente(String nombre, String nif, String domicilio) {
        this(nombre, nif, domicilio, "", "");
    }

    Cliente(String nombre, String nif, String domicilio, String telefono, String email) {
        this.nombre = nombre == null ? "" : nombre;
        this.nif = nif == null ? "" : nif;
        this.domicilio = domicilio == null ? "" : domicilio;
        this.telefono = telefono == null ? "" : telefono;
        this.email = email == null ? "" : email;
    }

    JSONObject toJson() throws Exception {
        JSONObject o = new JSONObject();
        o.put("nombre", nombre);
        o.put("nif", nif);
        o.put("domicilio", domicilio);
        o.put("telefono", telefono);
        o.put("email", email);
        return o;
    }
}

final class Producto {
    String desc;
    double precio;
    int iva;

    Producto(String desc, double precio, int iva) {
        this.desc = desc == null ? "" : desc;
        this.precio = precio;
        this.iva = iva;
    }

    JSONObject toJson() throws Exception {
        JSONObject o = new JSONObject();
        o.put("desc", desc);
        o.put("precio", precio);
        o.put("iva", iva);
        return o;
    }
}

final class Item {
    String desc;
    double cant;
    double precio;
    int iva;

    Item(String desc, double cant, double precio, int iva) {
        this.desc = desc;
        this.cant = cant;
        this.precio = precio;
        this.iva = iva;
    }

    double subtotal() {
        return cant * precio;
    }

    double total() {
        return subtotal() * (1 + iva / 100.0);
    }
}

/** Persistencia equivalente a clientes.json, productos.json y config.json del programa de escritorio. */
final class JsonStore {
    private final Context context;
    String lastWarning;

    JsonStore(Context context) {
        this.context = context.getApplicationContext();
    }

    private File file(String name) {
        return new File(context.getFilesDir(), name);
    }

    private String read(String name) throws Exception {
        File f = file(name);
        try (FileInputStream in = new FileInputStream(f);
             java.io.ByteArrayOutputStream buffer = new java.io.ByteArrayOutputStream()) {
            byte[] chunk = new byte[8192];
            int n;
            while ((n = in.read(chunk)) != -1) buffer.write(chunk, 0, n);
            return new String(buffer.toByteArray(), StandardCharsets.UTF_8).trim();
        }
    }

    private boolean write(String name, String content) {
        try (FileOutputStream out = new FileOutputStream(file(name))) {
            out.write(content.getBytes(StandardCharsets.UTF_8));
            return true;
        } catch (Exception e) {
            lastWarning = "No se pudo guardar en '" + name + "': " + e.getMessage();
            return false;
        }
    }

    static String firstNonEmpty(JSONObject o, String... keys) {
        for (String key : keys) {
            String value = o.optString(key, "").trim();
            if (!value.isEmpty()) return value;
        }
        return "";
    }

    List<Cliente> loadClientes() {
        List<Cliente> defaults = new ArrayList<>();
        defaults.add(new Cliente("Cliente Mostrador", "", ""));
        try {
            if (!file("clientes.json").exists()) {
                saveClientes(defaults);
                return defaults;
            }
            String content = read("clientes.json");
            if (content.isEmpty()) {
                saveClientes(defaults);
                return defaults;
            }
            JSONArray array = new JSONArray(content);
            List<Cliente> result = new ArrayList<>();
            for (int i = 0; i < array.length(); i++) {
                JSONObject o = array.getJSONObject(i);
                result.add(new Cliente(o.optString("nombre"), o.optString("nif"), o.optString("domicilio"),
                        firstNonEmpty(o, "telefono", "teléfono", "movil", "móvil", "phone"),
                        firstNonEmpty(o, "email", "correo", "correo_electronico", "correo_electrónico")));
            }
            return result;
        } catch (Exception e) {
            lastWarning = "No se pudo leer 'clientes.json': " + e.getMessage() + ". Se usarán datos temporales.";
            return defaults;
        }
    }

    boolean saveClientes(List<Cliente> clientes) {
        try {
            JSONArray array = new JSONArray();
            for (Cliente c : clientes) array.put(c.toJson());
            return write("clientes.json", array.toString(4));
        } catch (Exception e) {
            lastWarning = e.getMessage();
            return false;
        }
    }

    List<Producto> loadProductos() {
        List<Producto> defaults = new ArrayList<>();
        defaults.add(new Producto("Cafe con Leche", 1.50, 10));
        defaults.add(new Producto("Tarta de Queso", 4.00, 10));
        defaults.add(new Producto("Refresco", 2.00, 21));
        try {
            if (!file("productos.json").exists()) {
                saveProductos(defaults);
                return defaults;
            }
            String content = read("productos.json");
            if (content.isEmpty()) {
                saveProductos(defaults);
                return defaults;
            }
            JSONArray array = new JSONArray(content);
            List<Producto> result = new ArrayList<>();
            for (int i = 0; i < array.length(); i++) {
                JSONObject o = array.getJSONObject(i);
                result.add(new Producto(o.optString("desc"), o.optDouble("precio", 0), o.optInt("iva", 10)));
            }
            return result;
        } catch (Exception e) {
            lastWarning = "No se pudo leer 'productos.json': " + e.getMessage() + ". Se usarán datos temporales.";
            return defaults;
        }
    }

    boolean saveProductos(List<Producto> productos) {
        try {
            JSONArray array = new JSONArray();
            for (Producto p : productos) array.put(p.toJson());
            return write("productos.json", array.toString(4));
        } catch (Exception e) {
            lastWarning = e.getMessage();
            return false;
        }
    }

    /** Devuelve {ultimo_num, anio}. */
    int[] loadConfig(int currentYear) {
        try {
            if (!file("config.json").exists()) {
                saveConfig(0, currentYear);
                return new int[]{0, currentYear};
            }
            String content = read("config.json");
            if (content.isEmpty()) {
                saveConfig(0, currentYear);
                return new int[]{0, currentYear};
            }
            JSONObject o = new JSONObject(content);
            int ultimo = o.optInt("ultimo_num", 0);
            int anio = o.optInt("anio", currentYear);
            if (anio != currentYear) {
                ultimo = 0;
                anio = currentYear;
                saveConfig(ultimo, anio);
            }
            return new int[]{ultimo, anio};
        } catch (Exception e) {
            lastWarning = "No se pudo leer 'config.json': " + e.getMessage() + ". Se usarán datos temporales.";
            return new int[]{0, currentYear};
        }
    }

    boolean saveConfig(int ultimoNum, int anio) {
        try {
            JSONObject o = new JSONObject();
            o.put("ultimo_num", ultimoNum);
            o.put("anio", anio);
            return write("config.json", o.toString(4));
        } catch (Exception e) {
            lastWarning = e.getMessage();
            return false;
        }
    }
}
