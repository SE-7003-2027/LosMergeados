package mx.losmergeados.recomendador.discovery;

/** Valida dígitos de control y convierte ISBN-10 a su ISBN-13 equivalente. */
public final class Isbn {
    private Isbn() {}

    /** @return ISBN-13 canónico, o cadena vacía si el dato no es un ISBN válido. */
    public static String canonical(String raw) {
        if (raw == null) return "";
        String value = raw.replaceAll("[\\s-]", "").toUpperCase(java.util.Locale.ROOT);
        if (value.matches("[0-9]{9}[0-9X]")) {
            int sum = 0;
            for (int i = 0; i < 10; i++) sum += (10 - i) * (value.charAt(i) == 'X' ? 10 : value.charAt(i) - '0');
            if (sum % 11 != 0) return "";
            String prefix = "978" + value.substring(0, 9);
            return prefix + checkDigit(prefix);
        }
        if (!value.matches("97[89][0-9]{10}")) return "";
        return checkDigit(value.substring(0, 12)) == value.charAt(12) - '0' ? value : "";
    }

    private static int checkDigit(String prefix) {
        int sum = 0;
        for (int i = 0; i < 12; i++) sum += (prefix.charAt(i) - '0') * (i % 2 == 0 ? 1 : 3);
        return (10 - sum % 10) % 10;
    }
}
