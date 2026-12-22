import java.lang.reflect.*;
import java.time.*;
import java.util.*;

/** Reads the keys that license_keys.mjs has signed with the service's code, and goes through the states of a trial. See test.sh. */
class LicenseTest {
  static int checks = 0;
  static void check(boolean ok, String what) { checks++; if (!ok) throw new AssertionError(what); }

  public static void main(String[] a) throws Exception {
    String publicKey = a[0], good = a[1], stranger = a[2], otherProduct = a[3], ended = a[4];
    Class<?> keyClass = Class.forName("com.jonnyzzz.ratchet.ide.LicenseKey");
    Object reader = keyClass.getField("Companion").get(null);
    Method read = reader.getClass().getMethod("read", String.class, String.class);
    read.setAccessible(true);
    Object key = read.invoke(reader, good, publicKey), old = read.invoke(reader, ended, publicKey);
    check(key != null, "a key of the service is accepted");
    check(read.invoke(reader, " " + good.substring(0, 40) + "\n" + good.substring(40) + "\n", publicKey) != null, "line breaks from an email are fine");
    check(read.invoke(reader, stranger, publicKey) == null, "a key that somebody else signed");
    check(read.invoke(reader, otherProduct, publicKey) == null, "a key for another product");
    char last = good.charAt(10);
    check(read.invoke(reader, good.substring(0, 10) + (last == 'A' ? 'B' : 'A') + good.substring(11), publicKey) == null, "a changed key");
    check(read.invoke(reader, good, "") == null, "no public key in the build");
    for (String text : List.of("", "x", "a.b", "a.b.c", "....")) check(read.invoke(reader, text, publicKey) == null, "nonsense: " + text);

    Class<?> use = Class.forName("com.jonnyzzz.ratchet.ide.Use"), status = Class.forName("com.jonnyzzz.ratchet.ide.SupportStatus");
    Object statuses = status.getField("Companion").get(null);
    Method of = Arrays.stream(statuses.getClass().getMethods()).filter(m -> m.getName().equals("of")).findFirst().orElseThrow();
    of.setAccessible(true);
    Instant now = Instant.now();
    Object personal = use.getField("PERSONAL").get(null), work = use.getField("WORK").get(null), undecided = use.getField("UNDECIDED").get(null);
    Object[][] cases = {
      {undecided, null, null, "Undecided"}, {personal, null, null, "Personal"}, {personal, now.minus(Duration.ofDays(90)), null, "Personal"},
      {work, now, null, "Trial(daysLeft=30)"}, {work, now.minus(Duration.ofDays(29)), null, "Trial(daysLeft=1)"},
      {work, now.minus(Duration.ofDays(30)), null, "TrialOver"}, {work, null, null, "TrialOver"},
      {work, now.minus(Duration.ofDays(90)), key, "Subscribed"}, {undecided, null, key, "Subscribed"},
      {work, now, old, "SubscriptionOver"}, {personal, null, old, "Personal"},
    };
    for (Object[] c : cases) {
      String result = of.invoke(statuses, c[0], c[1], c[2], now).toString();
      check(result.startsWith((String) c[3]), c[3] + " expected, and not " + result);
    }
    // Who forbids analytics on a computer
    Class<?> config = Class.forName("com.jonnyzzz.ratchet.ide.Config");
    Method forbidden = config.getMethod("analyticsForbidden", Map.class);
    forbidden.setAccessible(true);
    Object[][] environments = {
      {Map.of(), false}, {Map.of("RATCHET_IDE_ANALYTICS", "0"), true}, {Map.of("RATCHET_IDE_ANALYTICS", " OFF "), true}, {Map.of("RATCHET_IDE_ANALYTICS", "1"), false},
      {Map.of("DO_NOT_TRACK", "1"), true}, {Map.of("DO_NOT_TRACK", "0"), false}, {Map.of("DO_NOT_TRACK", ""), false}, {Map.of("RATCHET_IDE_ANALYTICS", "1", "DO_NOT_TRACK", "1"), true},
    };
    for (Object[] e : environments) check(forbidden.invoke(config.getField("INSTANCE").get(null), e[0]).equals(e[1]), e[0] + " has to give " + e[1]);
    System.out.println(checks + " checks of license keys and the trial passed");
  }
}
