package org.robolectric.shadows;

import static android.os.Build.VERSION_CODES.CINNAMON_BUN;
import static android.os.Build.VERSION_CODES.Q;
import static com.google.common.truth.Truth.assertThat;
import static java.nio.charset.StandardCharsets.US_ASCII;
import static org.junit.Assume.assumeFalse;
import static org.robolectric.Shadows.shadowOf;

import android.net.DnsResolver;
import android.net.dns.HttpsEndpoint;
import android.net.dns.HttpsRecord;
import android.os.CancellationSignal;
import android.os.Looper;
import androidx.test.ext.junit.runners.AndroidJUnit4;
import com.google.common.base.Splitter;
import java.net.Inet4Address;
import java.net.InetAddress;
import java.net.UnknownHostException;
import java.nio.ByteBuffer;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.concurrent.Executor;
import org.junit.Before;
import org.junit.Rule;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.annotation.Config;
import org.robolectric.junit.rules.SetSystemPropertyRule;
import org.robolectric.shadows.ShadowDnsResolver.HttpsRecordData;

@RunWith(AndroidJUnit4.class)
@Config(minSdk = Q)
public class ShadowDnsResolverTest {
  private static final int NXDOMAIN = 3;
  private static final InetAddress V4 = address(192, 0, 2, 1);
  private static final InetAddress V6 =
      address(0x20, 0x01, 0x0d, 0xb8, 0, 0, 0, 0, 0, 0, 0, 0, 0, 0, 0, 1);
  private static final InetAddress LOOPBACK_V4 = address(127, 0, 0, 1);
  private static final InetAddress LOOPBACK_V6 =
      address(0, 0, 0, 0, 0, 0, 0, 0, 0, 0, 0, 0, 0, 0, 0, 1);

  private static final String HERMETIC = "robolectric.dnsResolver.hermetic";
  private static final int TYPE_TXT = 16;

  @Rule public final SetSystemPropertyRule systemProperties = new SetSystemPropertyRule();

  private final DnsResolver resolver = DnsResolver.getInstance();
  private final RecordingExecutor executor = new RecordingExecutor();

  /** Most tests rely on unknown names being NXDOMAIN, so they run without host lookups. */
  @Before
  public void setUp() {
    systemProperties.set(HERMETIC, "true");
  }

  @Test
  public void hostLookup_localhostAndLocalHostname_resolveThroughHost() throws Exception {
    systemProperties.clear(HERMETIC);
    String hostname = localHostname();
    List<InetAddress> expected = Arrays.asList(InetAddress.getAllByName(hostname));
    RecordingCallback<List<InetAddress>> local = new RecordingCallback<>();
    RecordingCallback<List<InetAddress>> localhost = new RecordingCallback<>();

    resolver.query(null, hostname, DnsResolver.FLAG_EMPTY, executor, null, local);
    resolver.query(null, "localhost", DnsResolver.FLAG_EMPTY, executor, null, localhost);
    shadowOf(Looper.getMainLooper()).idle();

    assertThat(local.error).isNull();
    assertThat(local.rcode).isEqualTo(0);
    assertThat(local.answer).containsExactlyElementsIn(expected).inOrder();
    assertThat(localhost.answer).containsExactly(LOOPBACK_V4);
    assertThat(localhost.rcode).isEqualTo(0);
  }

  @Test
  public void hostLookup_typeA_filtersHostAnswer() throws Exception {
    systemProperties.clear(HERMETIC);
    String hostname = localHostname();
    List<InetAddress> expected = new ArrayList<>();
    for (InetAddress address : InetAddress.getAllByName(hostname)) {
      if (address instanceof Inet4Address) {
        expected.add(address);
      }
    }
    RecordingCallback<List<InetAddress>> callback = new RecordingCallback<>();

    resolver.query(
        null, hostname, DnsResolver.TYPE_A, DnsResolver.FLAG_EMPTY, executor, null, callback);
    shadowOf(Looper.getMainLooper()).idle();

    assertThat(callback.rcode).isEqualTo(0);
    assertThat(callback.answer).containsExactlyElementsIn(expected).inOrder();
  }

  @Test
  public void hostLookup_invalidName_returnsNxdomain() {
    systemProperties.clear(HERMETIC);
    RecordingCallback<List<InetAddress>> callback = new RecordingCallback<>();

    resolver.query(null, "something.invalid", DnsResolver.FLAG_EMPTY, executor, null, callback);
    shadowOf(Looper.getMainLooper()).idle();

    assertThat(callback.error).isNull();
    assertThat(callback.answer).isEmpty();
    assertThat(callback.rcode).isEqualTo(NXDOMAIN);
  }

  @Test
  public void hermetic_localHostname_returnsNxdomainWithoutLookup() throws Exception {
    String hostname = localHostname();
    assertThat(InetAddress.getAllByName(hostname)).isNotEmpty();
    RecordingCallback<List<InetAddress>> callback = new RecordingCallback<>();

    resolver.query(null, hostname, DnsResolver.FLAG_EMPTY, executor, null, callback);
    shadowOf(Looper.getMainLooper()).idle();

    assertThat(callback.answer).isEmpty();
    assertThat(callback.rcode).isEqualTo(NXDOMAIN);
  }

  @Test
  public void hostLookup_rawQueryA_returnsHostAddresses() throws Exception {
    systemProperties.clear(HERMETIC);
    String hostname = localHostname();
    List<byte[]> expected = new ArrayList<>();
    for (InetAddress address : InetAddress.getAllByName(hostname)) {
      if (address instanceof Inet4Address) {
        expected.add(address.getAddress());
      }
    }
    RecordingCallback<byte[]> callback = new RecordingCallback<>();

    resolver.rawQuery(
        null,
        buildQuery(0x4242, hostname, DnsResolver.TYPE_A),
        DnsResolver.FLAG_EMPTY,
        executor,
        null,
        callback);
    shadowOf(Looper.getMainLooper()).idle();

    ParsedResponse response = ParsedResponse.parse(callback.answer);
    assertThat(response.id).isEqualTo(0x4242);
    assertThat(response.rcode).isEqualTo(0);
    assertThat(response.answers).hasSize(expected.size());
    for (int i = 0; i < expected.size(); i++) {
      assertThat(response.answers.get(i)).isEqualTo(expected.get(i));
    }
  }

  @Test
  public void hostLookup_rawQueryOtherType_returnsEmptyNoError() {
    systemProperties.clear(HERMETIC);
    RecordingCallback<byte[]> callback = new RecordingCallback<>();

    resolver.rawQuery(
        null,
        buildQuery(7, "something.invalid", TYPE_TXT),
        DnsResolver.FLAG_EMPTY,
        executor,
        null,
        callback);
    shadowOf(Looper.getMainLooper()).idle();

    ParsedResponse response = ParsedResponse.parse(callback.answer);
    assertThat(response.rcode).isEqualTo(0);
    assertThat(response.questionType).isEqualTo(TYPE_TXT);
    assertThat(response.answers).isEmpty();
    assertThat(callback.rcode).isEqualTo(0);
  }

  @Test
  @Config(minSdk = CINNAMON_BUN)
  public void hostLookup_httpsQuery_returnsHostAddressesWithoutRecords() throws Exception {
    systemProperties.clear(HERMETIC);
    String hostname = localHostname();
    List<InetAddress> expected = Arrays.asList(InetAddress.getAllByName(hostname));
    RecordingCallback<HttpsEndpoint> callback = new RecordingCallback<>();
    RecordingCallback<HttpsEndpoint> invalid = new RecordingCallback<>();

    resolver.query(null, hostname, DnsResolver.FLAG_EMPTY, executor, 0, null, callback);
    resolver.query(null, "something.invalid", DnsResolver.FLAG_EMPTY, executor, 0, null, invalid);
    shadowOf(Looper.getMainLooper()).idle();

    assertThat(callback.rcode).isEqualTo(0);
    assertThat(callback.answer.getHttpsRecords()).isEmpty();
    assertThat(callback.answer.getIpAddresses()).containsExactlyElementsIn(expected).inOrder();
    assertThat(invalid.rcode).isEqualTo(NXDOMAIN);
    assertThat(invalid.answer.getHttpsRecords()).isEmpty();
    assertThat(invalid.answer.getIpAddresses()).isEmpty();
  }

  /**
   * Returns this machine's hostname, which the host resolves without the network. The localhost
   * special case would hide the host lookup, so a machine named localhost skips these tests.
   */
  private static String localHostname() throws UnknownHostException {
    String hostname = InetAddress.getLocalHost().getHostName();
    assumeFalse(hostname.equalsIgnoreCase("localhost"));
    return hostname;
  }

  @Test
  public void query_allTypes_returnsSetAnswer() {
    ShadowDnsResolver.setAnswer("example.com", List.of(V4, V6));
    RecordingCallback<List<InetAddress>> callback = new RecordingCallback<>();

    resolver.query(null, "example.com", DnsResolver.FLAG_EMPTY, executor, null, callback);
    shadowOf(Looper.getMainLooper()).idle();

    assertThat(callback.answer).containsExactly(V4, V6).inOrder();
    assertThat(callback.rcode).isEqualTo(0);
    assertThat(callback.error).isNull();
    assertThat(executor.count).isEqualTo(1);
  }

  @Test
  public void query_isCaseInsensitiveAndIgnoresTrailingDot() {
    ShadowDnsResolver.setAnswer("Example.COM", List.of(V4));
    RecordingCallback<List<InetAddress>> callback = new RecordingCallback<>();

    resolver.query(null, "example.com.", DnsResolver.FLAG_EMPTY, executor, null, callback);
    shadowOf(Looper.getMainLooper()).idle();

    assertThat(callback.answer).containsExactly(V4);
  }

  @Test
  public void query_typeA_returnsOnlyIpv4() {
    ShadowDnsResolver.setAnswer("example.com", List.of(V4, V6));
    RecordingCallback<List<InetAddress>> callback = new RecordingCallback<>();

    resolver.query(
        null, "example.com", DnsResolver.TYPE_A, DnsResolver.FLAG_EMPTY, executor, null, callback);
    shadowOf(Looper.getMainLooper()).idle();

    assertThat(callback.answer).containsExactly(V4);
    assertThat(callback.rcode).isEqualTo(0);
  }

  @Test
  public void query_typeAaaa_returnsOnlyIpv6() {
    ShadowDnsResolver.setAnswer("example.com", List.of(V4, V6));
    RecordingCallback<List<InetAddress>> callback = new RecordingCallback<>();

    resolver.query(
        null,
        "example.com",
        DnsResolver.TYPE_AAAA,
        DnsResolver.FLAG_EMPTY,
        executor,
        null,
        callback);
    shadowOf(Looper.getMainLooper()).idle();

    assertThat(callback.answer).containsExactly(V6);
    assertThat(callback.rcode).isEqualTo(0);
  }

  @Test
  public void query_typeAaaa_hostWithOnlyIpv4_returnsEmptyNoError() {
    ShadowDnsResolver.setAnswer("example.com", List.of(V4));
    RecordingCallback<List<InetAddress>> callback = new RecordingCallback<>();

    resolver.query(
        null,
        "example.com",
        DnsResolver.TYPE_AAAA,
        DnsResolver.FLAG_EMPTY,
        executor,
        null,
        callback);
    shadowOf(Looper.getMainLooper()).idle();

    assertThat(callback.answer).isEmpty();
    assertThat(callback.rcode).isEqualTo(0);
  }

  @Test
  public void query_unknownHost_returnsEmptyListWithNxdomain() {
    RecordingCallback<List<InetAddress>> callback = new RecordingCallback<>();

    resolver.query(null, "unknown.example", DnsResolver.FLAG_EMPTY, executor, null, callback);
    shadowOf(Looper.getMainLooper()).idle();

    assertThat(callback.answer).isEmpty();
    assertThat(callback.rcode).isEqualTo(NXDOMAIN);
    assertThat(callback.error).isNull();
  }

  @Test
  public void query_setError_callsOnError() {
    ShadowDnsResolver.setError("example.com", DnsResolver.ERROR_SYSTEM);
    RecordingCallback<List<InetAddress>> callback = new RecordingCallback<>();

    resolver.query(null, "example.com", DnsResolver.FLAG_EMPTY, executor, null, callback);
    shadowOf(Looper.getMainLooper()).idle();

    assertThat(callback.answer).isNull();
    assertThat(callback.error).isNotNull();
    assertThat(callback.error.code).isEqualTo(DnsResolver.ERROR_SYSTEM);
    assertThat(callback.error.getCause()).isNotNull();
  }

  @Test
  public void query_setErrorWithCause_passesCause() {
    Exception cause = new Exception("boom");
    ShadowDnsResolver.setError("example.com", DnsResolver.ERROR_PARSE, cause);
    RecordingCallback<List<InetAddress>> callback = new RecordingCallback<>();

    resolver.query(
        null, "example.com", DnsResolver.TYPE_A, DnsResolver.FLAG_EMPTY, executor, null, callback);
    shadowOf(Looper.getMainLooper()).idle();

    assertThat(callback.error.code).isEqualTo(DnsResolver.ERROR_PARSE);
    assertThat(callback.error).hasCauseThat().isSameInstanceAs(cause);
  }

  @Test
  public void query_localhost_returnsLoopback() {
    RecordingCallback<List<InetAddress>> all = new RecordingCallback<>();
    RecordingCallback<List<InetAddress>> aaaa = new RecordingCallback<>();

    resolver.query(null, "localhost", DnsResolver.FLAG_EMPTY, executor, null, all);
    resolver.query(
        null, "localhost", DnsResolver.TYPE_AAAA, DnsResolver.FLAG_EMPTY, executor, null, aaaa);
    shadowOf(Looper.getMainLooper()).idle();

    assertThat(all.answer).containsExactly(LOOPBACK_V4);
    assertThat(all.rcode).isEqualTo(0);
    assertThat(aaaa.answer).containsExactly(LOOPBACK_V6);
  }

  @Test
  public void query_isDeliveredWhenMainLooperRuns() {
    ShadowDnsResolver.setAnswer("example.com", List.of(V4));
    RecordingCallback<List<InetAddress>> callback = new RecordingCallback<>();

    resolver.query(null, "example.com", DnsResolver.FLAG_EMPTY, executor, null, callback);

    assertThat(callback.calls).isEqualTo(0);
    shadowOf(Looper.getMainLooper()).idle();
    assertThat(callback.calls).isEqualTo(1);
  }

  @Test
  public void query_alreadyCancelled_neverCallsBack() {
    ShadowDnsResolver.setAnswer("example.com", List.of(V4));
    CancellationSignal signal = new CancellationSignal();
    signal.cancel();
    RecordingCallback<List<InetAddress>> callback = new RecordingCallback<>();

    resolver.query(null, "example.com", DnsResolver.FLAG_EMPTY, executor, signal, callback);
    resolver.query(
        null,
        "example.com",
        DnsResolver.TYPE_A,
        DnsResolver.FLAG_EMPTY,
        executor,
        signal,
        callback);
    shadowOf(Looper.getMainLooper()).idle();

    assertThat(callback.calls).isEqualTo(0);
    assertThat(executor.count).isEqualTo(0);
  }

  @Test
  public void query_cancelledBeforeDelivery_neverCallsBack() {
    ShadowDnsResolver.setAnswer("example.com", List.of(V4));
    CancellationSignal signal = new CancellationSignal();
    RecordingCallback<List<InetAddress>> callback = new RecordingCallback<>();

    resolver.query(null, "example.com", DnsResolver.FLAG_EMPTY, executor, signal, callback);
    signal.cancel();
    shadowOf(Looper.getMainLooper()).idle();

    assertThat(callback.calls).isEqualTo(0);
  }

  @Test
  public void rawQuery_hostname_returnsWellFormedResponse() {
    ShadowDnsResolver.setAnswer("example.com", List.of(V4, V6));
    RecordingCallback<byte[]> callback = new RecordingCallback<>();

    resolver.rawQuery(
        null,
        "example.com",
        DnsResolver.CLASS_IN,
        DnsResolver.TYPE_AAAA,
        DnsResolver.FLAG_EMPTY,
        executor,
        null,
        callback);
    shadowOf(Looper.getMainLooper()).idle();

    assertThat(callback.rcode).isEqualTo(0);
    ParsedResponse response = ParsedResponse.parse(callback.answer);
    assertThat(response.isResponse).isTrue();
    assertThat(response.rcode).isEqualTo(0);
    assertThat(response.questionName).isEqualTo("example.com");
    assertThat(response.questionType).isEqualTo(DnsResolver.TYPE_AAAA);
    assertThat(response.answers).hasSize(1);
    assertThat(response.answers.get(0)).isEqualTo(V6.getAddress());
  }

  @Test
  public void rawQuery_bytes_echoesIdAndAnswers() {
    ShadowDnsResolver.setAnswer("example.com", List.of(V4, V6));
    RecordingCallback<byte[]> callback = new RecordingCallback<>();

    resolver.rawQuery(
        null,
        buildQuery(0x1234, "example.com", DnsResolver.TYPE_A),
        DnsResolver.FLAG_EMPTY,
        executor,
        null,
        callback);
    shadowOf(Looper.getMainLooper()).idle();

    ParsedResponse response = ParsedResponse.parse(callback.answer);
    assertThat(response.id).isEqualTo(0x1234);
    assertThat(response.rcode).isEqualTo(0);
    assertThat(response.questionName).isEqualTo("example.com");
    assertThat(response.questionType).isEqualTo(DnsResolver.TYPE_A);
    assertThat(response.answers).hasSize(1);
    assertThat(response.answers.get(0)).isEqualTo(V4.getAddress());
    assertThat(callback.rcode).isEqualTo(0);
  }

  @Test
  public void rawQuery_bytes_unknownHost_returnsNxdomainPacket() {
    RecordingCallback<byte[]> callback = new RecordingCallback<>();

    resolver.rawQuery(
        null,
        buildQuery(0xbeef, "unknown.example", DnsResolver.TYPE_A),
        DnsResolver.FLAG_EMPTY,
        executor,
        null,
        callback);
    shadowOf(Looper.getMainLooper()).idle();

    ParsedResponse response = ParsedResponse.parse(callback.answer);
    assertThat(response.id).isEqualTo(0xbeef);
    assertThat(response.rcode).isEqualTo(NXDOMAIN);
    assertThat(response.answers).isEmpty();
    assertThat(callback.rcode).isEqualTo(NXDOMAIN);
  }

  @Test
  public void rawQuery_setError_callsOnError() {
    ShadowDnsResolver.setError("example.com", DnsResolver.ERROR_SYSTEM);
    RecordingCallback<byte[]> callback = new RecordingCallback<>();

    resolver.rawQuery(
        null,
        "example.com",
        DnsResolver.CLASS_IN,
        DnsResolver.TYPE_A,
        DnsResolver.FLAG_EMPTY,
        executor,
        null,
        callback);
    shadowOf(Looper.getMainLooper()).idle();

    assertThat(callback.error.code).isEqualTo(DnsResolver.ERROR_SYSTEM);
  }

  @Test
  public void rawQuery_alreadyCancelled_neverCallsBack() {
    CancellationSignal signal = new CancellationSignal();
    signal.cancel();
    RecordingCallback<byte[]> callback = new RecordingCallback<>();

    resolver.rawQuery(
        null,
        buildQuery(1, "example.com", DnsResolver.TYPE_A),
        DnsResolver.FLAG_EMPTY,
        executor,
        signal,
        callback);
    resolver.rawQuery(
        null,
        "example.com",
        DnsResolver.CLASS_IN,
        DnsResolver.TYPE_A,
        DnsResolver.FLAG_EMPTY,
        executor,
        signal,
        callback);
    shadowOf(Looper.getMainLooper()).idle();

    assertThat(callback.calls).isEqualTo(0);
  }

  @Test
  public void reset_clearsAnswersAndErrors() {
    ShadowDnsResolver.setAnswer("example.com", List.of(V4));
    ShadowDnsResolver.setError("broken.example", DnsResolver.ERROR_SYSTEM);
    ShadowDnsResolver.reset();
    RecordingCallback<List<InetAddress>> answered = new RecordingCallback<>();
    RecordingCallback<List<InetAddress>> broken = new RecordingCallback<>();

    resolver.query(null, "example.com", DnsResolver.FLAG_EMPTY, executor, null, answered);
    resolver.query(null, "broken.example", DnsResolver.FLAG_EMPTY, executor, null, broken);
    shadowOf(Looper.getMainLooper()).idle();

    assertThat(answered.answer).isEmpty();
    assertThat(answered.rcode).isEqualTo(NXDOMAIN);
    assertThat(broken.error).isNull();
    assertThat(broken.rcode).isEqualTo(NXDOMAIN);
  }

  @Test
  @Config(minSdk = CINNAMON_BUN)
  public void httpsQuery_returnsRecordsAndAddresses() {
    InetAddress hint4 = address(192, 0, 2, 7);
    InetAddress hint6 = address(0x20, 0x01, 0x0d, 0xb8, 0, 0, 0, 0, 0, 0, 0, 0, 0, 0, 0, 7);
    ShadowDnsResolver.setAnswer("example.com", List.of(V4, V6));
    ShadowDnsResolver.setHttpsAnswer(
        "example.com",
        List.of(
            HttpsRecordData.newBuilder().setPriority(2).setTargetName("backup.example").build(),
            HttpsRecordData.newBuilder()
                .setPriority(1)
                .setTargetName("svc.example.com")
                .setAlpnIds(List.of("h2", "h3"))
                .setPort(8443)
                .setIpv4Hints(List.of(hint4))
                .setIpv6Hints(List.of(hint6, V6))
                .build()));
    RecordingCallback<HttpsEndpoint> callback = new RecordingCallback<>();

    resolver.query(
        null,
        "example.com",
        DnsResolver.FLAG_EMPTY,
        executor,
        DnsResolver.HTTPS_QUERY_WAIT_AUTO,
        null,
        callback);
    assertThat(callback.calls).isEqualTo(0);
    shadowOf(Looper.getMainLooper()).idle();

    assertThat(callback.error).isNull();
    assertThat(callback.rcode).isEqualTo(0);
    assertThat(executor.count).isEqualTo(1);
    List<HttpsRecord> records = callback.answer.getHttpsRecords();
    assertThat(records).hasSize(2);
    HttpsRecord first = records.get(0);
    assertThat(first.getPriority()).isEqualTo(1);
    assertThat(first.getTargetName()).isEqualTo("svc.example.com");
    assertThat(first.getOwnerName()).isEqualTo("example.com");
    // HttpsRecord adds the default "http/1.1" when the record has no no-default-alpn key.
    assertThat(first.getAlpnIds()).containsExactly("h2", "h3", "http/1.1").inOrder();
    assertThat(first.getPort()).isEqualTo(8443);
    assertThat(first.getIpAddressHints()).containsExactly(hint4, hint6, V6);
    assertThat(records.get(1).getPriority()).isEqualTo(2);
    assertThat(records.get(1).getTargetName()).isEqualTo("backup.example");
    assertThat(callback.answer.getIpAddresses()).containsExactly(V4, V6, hint4, hint6).inOrder();
  }

  @Test
  @Config(minSdk = CINNAMON_BUN)
  public void httpsQuery_noHttpsRecord_returnsAddressesOnly() {
    ShadowDnsResolver.setAnswer("example.com", List.of(V4));
    RecordingCallback<HttpsEndpoint> callback = new RecordingCallback<>();

    resolver.query(null, "example.com", DnsResolver.FLAG_EMPTY, executor, 0, null, callback);
    shadowOf(Looper.getMainLooper()).idle();

    assertThat(callback.rcode).isEqualTo(0);
    assertThat(callback.answer.getHttpsRecords()).isEmpty();
    assertThat(callback.answer.getIpAddresses()).containsExactly(V4);
  }

  @Test
  @Config(minSdk = CINNAMON_BUN)
  public void httpsQuery_unknownHost_returnsEmptyEndpointWithNxdomain() {
    RecordingCallback<HttpsEndpoint> callback = new RecordingCallback<>();

    resolver.query(null, "unknown.example", DnsResolver.FLAG_EMPTY, executor, 0, null, callback);
    shadowOf(Looper.getMainLooper()).idle();

    assertThat(callback.error).isNull();
    assertThat(callback.rcode).isEqualTo(NXDOMAIN);
    assertThat(callback.answer.getHttpsRecords()).isEmpty();
    assertThat(callback.answer.getIpAddresses()).isEmpty();
  }

  @Test
  @Config(minSdk = CINNAMON_BUN)
  public void httpsQuery_setError_callsOnError() {
    ShadowDnsResolver.setHttpsAnswer("example.com", List.of(HttpsRecordData.newBuilder().build()));
    ShadowDnsResolver.setError("example.com", DnsResolver.ERROR_SYSTEM);
    RecordingCallback<HttpsEndpoint> callback = new RecordingCallback<>();

    resolver.query(null, "example.com", DnsResolver.FLAG_EMPTY, executor, 0, null, callback);
    shadowOf(Looper.getMainLooper()).idle();

    assertThat(callback.answer).isNull();
    assertThat(callback.error.code).isEqualTo(DnsResolver.ERROR_SYSTEM);
  }

  @Test
  @Config(minSdk = CINNAMON_BUN)
  public void httpsQuery_cancelled_neverCallsBack() {
    ShadowDnsResolver.setHttpsAnswer("example.com", List.of(HttpsRecordData.newBuilder().build()));
    CancellationSignal alreadyCancelled = new CancellationSignal();
    alreadyCancelled.cancel();
    CancellationSignal cancelledLater = new CancellationSignal();
    RecordingCallback<HttpsEndpoint> callback = new RecordingCallback<>();

    resolver.query(
        null, "example.com", DnsResolver.FLAG_EMPTY, executor, 0, alreadyCancelled, callback);
    resolver.query(
        null, "example.com", DnsResolver.FLAG_EMPTY, executor, 0, cancelledLater, callback);
    cancelledLater.cancel();
    shadowOf(Looper.getMainLooper()).idle();

    assertThat(callback.calls).isEqualTo(0);
  }

  private static InetAddress address(int... bytes) {
    byte[] address = new byte[bytes.length];
    for (int i = 0; i < bytes.length; i++) {
      address[i] = (byte) bytes[i];
    }
    try {
      return InetAddress.getByAddress(address);
    } catch (UnknownHostException e) {
      throw new AssertionError(e);
    }
  }

  private static byte[] buildQuery(int id, String name, int type) {
    ByteBuffer buffer = ByteBuffer.allocate(512);
    buffer.putShort((short) id);
    buffer.putShort((short) 0x0100); // RD
    buffer.putShort((short) 1); // QDCOUNT
    buffer.putShort((short) 0);
    buffer.putShort((short) 0);
    buffer.putShort((short) 0);
    for (String label : Splitter.on('.').split(name)) {
      buffer.put((byte) label.length());
      buffer.put(label.getBytes(US_ASCII));
    }
    buffer.put((byte) 0);
    buffer.putShort((short) type);
    buffer.putShort((short) DnsResolver.CLASS_IN);
    byte[] query = new byte[buffer.position()];
    buffer.flip();
    buffer.get(query);
    return query;
  }

  /** A minimal parser for the responses in these tests: one question, A/AAAA answers. */
  private static final class ParsedResponse {
    int id;
    boolean isResponse;
    int rcode;
    String questionName;
    int questionType;
    final List<byte[]> answers = new ArrayList<>();

    static ParsedResponse parse(byte[] packet) {
      ByteBuffer buffer = ByteBuffer.wrap(packet);
      ParsedResponse response = new ParsedResponse();
      response.id = buffer.getShort() & 0xffff;
      int flags = buffer.getShort() & 0xffff;
      response.isResponse = (flags & 0x8000) != 0;
      response.rcode = flags & 0xf;
      int questions = buffer.getShort() & 0xffff;
      int answerCount = buffer.getShort() & 0xffff;
      buffer.getShort();
      buffer.getShort();
      assertThat(questions).isEqualTo(1);
      StringBuilder name = new StringBuilder();
      for (int length = buffer.get(); length != 0; length = buffer.get()) {
        byte[] label = new byte[length];
        buffer.get(label);
        name.append(name.length() == 0 ? "" : ".").append(new String(label, US_ASCII));
      }
      response.questionName = name.toString();
      response.questionType = buffer.getShort() & 0xffff;
      assertThat(buffer.getShort() & 0xffff).isEqualTo(DnsResolver.CLASS_IN);
      for (int i = 0; i < answerCount; i++) {
        assertThat(buffer.getShort() & 0xffff).isEqualTo(0xc00c); // name points at the question
        assertThat(buffer.getShort() & 0xffff).isEqualTo(response.questionType);
        assertThat(buffer.getShort() & 0xffff).isEqualTo(DnsResolver.CLASS_IN);
        buffer.getInt(); // TTL
        byte[] data = new byte[buffer.getShort() & 0xffff];
        buffer.get(data);
        response.answers.add(data);
      }
      assertThat(buffer.hasRemaining()).isFalse();
      return response;
    }
  }

  private static final class RecordingExecutor implements Executor {
    int count;

    @Override
    public void execute(Runnable command) {
      count++;
      command.run();
    }
  }

  private static final class RecordingCallback<T> implements DnsResolver.Callback<T> {
    T answer;
    int rcode = -1;
    DnsResolver.DnsException error;
    int calls;

    @Override
    public void onAnswer(T answer, int rcode) {
      calls++;
      this.answer = answer;
      this.rcode = rcode;
    }

    @Override
    public void onError(DnsResolver.DnsException error) {
      calls++;
      this.error = error;
    }
  }
}
