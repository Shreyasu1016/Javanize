import java.io.*;
import java.nio.file.*;
import java.text.*;
import java.util.*;

public class LegacyApp {

    public static int indexOfFirst(List<String> names, String prefix) {
        for (int i = 0; i < names.size(); i++) {
            if (names.get(i).startsWith(prefix)) {
                return i;
            }
        }
        return -1;
    }

    public static List<String> shoutActive(List<String> names) {
        List<String> result = new ArrayList<String>();
        for (String name : names) {
            if (name.startsWith("A")) {
                result.add(name.toUpperCase());
            }
        }
        return result;
    }

    public static void dropBlank(List<String> names) {
        Iterator<String> it = names.iterator();
        while (it.hasNext()) {
            String name = it.next();
            if (name.trim().isEmpty()) {
                it.remove();
            }
        }
    }

    public static List<String> defaultTags() {
        return Collections.unmodifiableList(Arrays.asList("new", "sale", "featured"));
    }

    public static String joinCsv(String a, String b, String c) {
        return a + ", " + b + ", " + c;
    }

    public static String banner(String title) {
        return "{\n"
                + "  \"title\": \"" + title + "\",\n"
                + "  \"status\": \"ok\"\n"
                + "}";
    }

    public static String band(int score) {
        String band;
        switch (score / 10) {
            case 10:
            case 9:
                band = "A";
                break;
            case 8:
                band = "B";
                break;
            case 7:
                band = "C";
                break;
            default:
                band = "F";
        }
        return band;
    }

    public static int sizeOf(Object value) {
        if (value instanceof String) {
            String s = (String) value;
            return s.length();
        }
        if (value instanceof List) {
            List<?> l = (List<?>) value;
            return l.size();
        }
        return 0;
    }

    public static String firstLine(String path) throws IOException {
        BufferedReader reader = new BufferedReader(new FileReader(path));
        try {
            return reader.readLine();
        } finally {
            reader.close();
        }
    }

    public static void loadDriver() {
        try {
            Class.forName("com.example.Driver");
            Files.readString(Path.of("drivers.txt"));
        } catch (ClassNotFoundException e) {
            System.out.println("driver missing");
        } catch (IOException e) {
            System.out.println("driver missing");
        }
    }

    public static String stamp() {
        return new SimpleDateFormat("yyyy-MM-dd").format(new Date());
    }

    public static void sortAndPrint(List<String> names) {
        names.sort(new Comparator<String>() {
            @Override
            public int compare(String a, String b) {
                return a.compareTo(b);
            }
        });
        Runnable task = new Runnable() {
            @Override
            public void run() {
                System.out.println(names);
            }
        };
        task.run();
    }

    public static void main(String[] args) {
        List<String> names = new ArrayList<String>(Arrays.asList("Grace", "Ada", "Alan"));
        System.out.println("First A- name at index " + indexOfFirst(names, "A"));
        System.out.println(shoutActive(names));
        System.out.println("Csv: " + joinCsv("red", "green", "blue"));
        System.out.println(banner("weekly"));
        System.out.println("Band for 87: " + band(87));
        System.out.println("Size of names: " + sizeOf(names));
        System.out.println("Size of text: " + sizeOf("hello"));
        System.out.println("Stamp: " + stamp());
        System.out.println("Tags: " + defaultTags());
        loadDriver();
        try {
            String line = firstLine("data.txt");
            System.out.println("First line: " + line);
        } catch (IOException e) {
            System.out.println("Could not read the file");
        }
        sortAndPrint(names);
        for (String item : names) {
            System.out.println("item");
        }
    }
}
