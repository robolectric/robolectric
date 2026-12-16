package org.robolectric.shadows;

import static android.os.Build.VERSION_CODES.CINNAMON_BUN;
import static android.os.Build.VERSION_CODES.Q;
import static org.robolectric.util.reflector.Reflector.reflector;

import android.net.DnsResolver;
import android.net.DnsResolver.Callback;
import android.net.DnsResolver.DnsException;
import android.net.LinkProperties;
import android.net.Network;
import android.os.CancellationSignal;
import android.os.Handler;
import android.os.Looper;
import android.system.ErrnoException;
import android.system.OsConstants;
import java.io.ByteArrayOutputStream;
import java.net.Inet4Address;
import java.net.Inet6Address;
import java.net.InetAddress;
import java.net.UnknownHostException;
import java.nio.ByteBuffer;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.Executor;
import java.util.concurrent.atomic.AtomicInteger;
import javax.annotation.Nullable;
import org.robolectric.RuntimeEnvironment;
import org.robolectric.annotation.Implementation;
import org.robolectric.annotation.Implements;
import org.robolectric.annotation.RealObject;
import org.robolectric.annotation.Resetter;
import org.robolectric.shadow.api.Shadow;
import org.robolectric.util.reflector.Accessor;
import org.robolectric.util.reflector.Constructor;
import org.robolectric.util.reflector.ForType;
import org.robolectric.util.reflector.WithType;

/**
 * A {@link DnsResolver} that answers from the hostnames set with {@link #setAnswer}, {@link
 * #setHttpsAnswer} and {@link #setError}, and resolves any other hostname through the host, as
 * Robolectric does for {@link InetAddress}.
 *
 * <p>This covers the address queries ({@code query}), raw queries ({@code rawQuery}) and, on SDK
 * 37+, the HTTPS-record query that returns an {@code HttpsEndpoint}.
 *
 * <p>A hostname with no answer or error set is looked up with {@link InetAddress#getAllByName},
 * synchronously inside the call, and the addresses of the queried type are returned with rcode
 * {@code NOERROR}; an {@link UnknownHostException} gives an empty answer with rcode {@code
 * NXDOMAIN}. No DNS packet is ever sent: a {@code rawQuery} for an A or AAAA question is answered
 * from the same lookup, and one for any other type gets an empty {@code NOERROR} answer. {@code
 * localhost} always resolves to the loopback addresses. Hostnames are matched without regard to
 * ASCII case or a trailing dot.
 *
 * <p>Setting the system property {@code robolectric.dnsResolver.hermetic} to {@code true} turns off
 * the host lookup: every hostname with no answer or error set, other than {@code localhost}, then
 * gets an empty answer with rcode {@code NXDOMAIN}. The property is read on each query.
 *
 * <p>As on a device, results are delivered asynchronously. On a device the resolver's reply arrives
 * as a file descriptor event on the resolver's looper (the main looper, unless an app built its own
 * {@code DnsResolver} with a looper on SDK 37+), which then hands the result to the caller's
 * executor. This shadow posts to the same looper and calls back through the executor from there, so
 * in paused looper mode the callback runs when that looper is idled. A query whose {@link
 * CancellationSignal} is already cancelled, or is cancelled before delivery, never calls back.
 */
@Implements(value = DnsResolver.class, minSdk = Q)
public class ShadowDnsResolver {

  /** DNS response code for success, from RFC 1035. */
  private static final int RCODE_NOERROR = 0;

  /** DNS response code for a name that does not exist, from RFC 1035. */
  private static final int RCODE_NXDOMAIN = 3;

  private static final String LOCALHOST = "localhost";
  private static final String HERMETIC_PROPERTY = "robolectric.dnsResolver.hermetic";
  private static final int TTL_SECONDS = 300;

  private static final Map<String, List<InetAddress>> answers = new ConcurrentHashMap<>();
  private static final Map<String, DnsError> errors = new ConcurrentHashMap<>();
  private static final Map<String, List<HttpsRecordData>> httpsAnswers = new ConcurrentHashMap<>();
  private static final AtomicInteger nextQueryId = new AtomicInteger(1);

  @RealObject private DnsResolver realObject;

  /**
   * Sets the addresses that queries for {@code hostname} return, with rcode {@code NOERROR}. A
   * query for one record type returns only the addresses of that type, so an empty list, or a list
   * with no address of the queried type, gives an empty answer with rcode {@code NOERROR}, as a
   * name with no such records does on a device. This replaces any error set for the hostname.
   *
   * <p>On SDK 37+, these addresses are also the {@code HttpsEndpoint} IP addresses of an HTTPS
   * query, before any address hints from {@link #setHttpsAnswer}.
   */
  public static void setAnswer(String hostname, List<InetAddress> addresses) {
    String key = normalize(hostname);
    errors.remove(key);
    answers.put(key, Collections.unmodifiableList(new ArrayList<>(addresses)));
  }

  /**
   * Makes queries for {@code hostname} fail with a {@link DnsException} of the given code, one of
   * {@link DnsResolver#ERROR_SYSTEM} or {@link DnsResolver#ERROR_PARSE}. The exception's cause is
   * what a device typically reports for that code: an {@link ErrnoException} with {@code ETIMEDOUT}
   * for {@code ERROR_SYSTEM}, and none otherwise. This replaces any answer set for the hostname.
   */
  public static void setError(String hostname, int code) {
    setError(
        hostname,
        code,
        code == DnsResolver.ERROR_SYSTEM
            ? new ErrnoException("resNetworkResult", OsConstants.ETIMEDOUT)
            : null);
  }

  /**
   * Makes queries for {@code hostname} fail with a {@link DnsException} of the given code and
   * cause. This replaces any answer set for the hostname.
   */
  public static void setError(String hostname, int code, @Nullable Throwable cause) {
    String key = normalize(hostname);
    answers.remove(key);
    httpsAnswers.remove(key);
    errors.put(key, new DnsError(code, cause));
  }

  /**
   * Sets the HTTPS resource records (RFC 9460) that an SDK 37+ HTTPS query for {@code hostname}
   * returns, with rcode {@code NOERROR}. The {@code HttpsEndpoint} holds these records sorted by
   * priority, and its IP addresses are those set with {@link #setAnswer} followed by the records'
   * address hints, without duplicates, as the framework's {@code HttpsEndpointAccumulator} merges
   * them. A hostname with HTTPS records but no addresses set answers A and AAAA queries with an
   * empty {@code NOERROR} answer. This replaces any error set for the hostname.
   */
  public static void setHttpsAnswer(String hostname, List<HttpsRecordData> records) {
    String key = normalize(hostname);
    errors.remove(key);
    httpsAnswers.put(key, Collections.unmodifiableList(new ArrayList<>(records)));
  }

  /** Clears all answers, HTTPS answers and errors set on this shadow. */
  @Resetter
  public static void reset() {
    answers.clear();
    errors.clear();
    httpsAnswers.clear();
    nextQueryId.set(1);
  }

  /**
   * Answers, as the class documentation describes, with both the IPv4 and IPv6 addresses, rather
   * than sending A and AAAA queries. Unlike a device, the addresses are not sorted by RFC 6724.
   */
  @Implementation
  protected void query(
      @Nullable Network network,
      String domain,
      int flags,
      Executor executor,
      @Nullable CancellationSignal cancellationSignal,
      Callback<? super List<InetAddress>> callback) {
    if (isCanceled(cancellationSignal)) {
      return;
    }
    // On SDK 37+, DnsResolver#handleLocalhostQuery answers an all-types query for localhost with
    // the IPv4 loopback address only.
    String key = normalize(domain);
    boolean wantIpv6 = !LOCALHOST.equals(key) || answers.containsKey(key);
    deliverAddresses(key, true, wantIpv6, executor, cancellationSignal, callback);
  }

  /**
   * Answers, as the class documentation describes, with the addresses of {@code nsType}, {@link
   * DnsResolver#TYPE_A} or {@link DnsResolver#TYPE_AAAA}.
   */
  @Implementation
  protected void query(
      @Nullable Network network,
      String domain,
      int nsType,
      int flags,
      Executor executor,
      @Nullable CancellationSignal cancellationSignal,
      Callback<? super List<InetAddress>> callback) {
    if (isCanceled(cancellationSignal)) {
      return;
    }
    deliverAddresses(
        normalize(domain),
        nsType == DnsResolver.TYPE_A,
        nsType == DnsResolver.TYPE_AAAA,
        executor,
        cancellationSignal,
        callback);
  }

  /**
   * Answers the question in {@code query}, as the class documentation describes, with a DNS
   * response that echoes the query's id and question. A query that cannot be parsed fails with
   * {@link DnsResolver#ERROR_SYSTEM} and {@code EINVAL}, as netd rejects it.
   */
  @Implementation
  protected void rawQuery(
      @Nullable Network network,
      byte[] query,
      int flags,
      Executor executor,
      @Nullable CancellationSignal cancellationSignal,
      Callback<? super byte[]> callback) {
    if (isCanceled(cancellationSignal)) {
      return;
    }
    Question question = Question.parse(query);
    if (question == null) {
      DnsException error = invalidQuery();
      post(executor, cancellationSignal, () -> callback.onError(error));
      return;
    }
    deliverPacket(question, executor, cancellationSignal, callback);
  }

  /**
   * Answers, as the class documentation describes, with a DNS response for a question of {@code
   * nsClass} and {@code nsType}. Only {@code IN} class A and AAAA questions have answer records.
   */
  @Implementation
  protected void rawQuery(
      @Nullable Network network,
      String domain,
      int nsClass,
      int nsType,
      int flags,
      Executor executor,
      @Nullable CancellationSignal cancellationSignal,
      Callback<? super byte[]> callback) {
    if (isCanceled(cancellationSignal)) {
      return;
    }
    Question question = Question.of(nextQueryId.getAndIncrement(), domain, nsClass, nsType);
    if (question == null) {
      DnsException error = invalidQuery();
      post(executor, cancellationSignal, () -> callback.onError(error));
      return;
    }
    deliverPacket(question, executor, cancellationSignal, callback);
  }

  /**
   * Answers an SDK 37+ HTTPS query, as the class documentation describes. All of the answers are
   * available at once, so {@code httpsTimeoutMillis} has no effect. As in {@code
   * HttpsEndpointAccumulator}, a hostname with no HTTPS record gives an {@code HttpsEndpoint} with
   * no records, and an unknown hostname gives an empty {@code HttpsEndpoint} with rcode {@code
   * NXDOMAIN}; the callback never receives null. Unlike a device, the IP addresses are not sorted
   * by RFC 6724.
   */
  @Implementation(minSdk = CINNAMON_BUN)
  protected void query(
      @Nullable Network network,
      String domain,
      int flags,
      Executor executor,
      int httpsTimeoutMillis,
      @Nullable CancellationSignal cancellationSignal,
      Callback<?> callback) {
    if (isCanceled(cancellationSignal)) {
      return;
    }
    @SuppressWarnings("unchecked")
    Callback<Object> endpointCallback = (Callback<Object>) callback;
    String key = normalize(domain);
    DnsError error = errors.get(key);
    if (error != null) {
      DnsException exception = error.toException();
      post(executor, cancellationSignal, () -> endpointCallback.onError(exception));
      return;
    }
    List<InetAddress> addresses = lookup(key);
    int rcode = addresses == null ? RCODE_NXDOMAIN : RCODE_NOERROR;
    List<HttpsRecordData> records = httpsAnswers.get(key);
    Object endpoint =
        HttpsEndpoints.create(
            network,
            key,
            addresses == null ? Collections.emptyList() : addresses,
            records == null ? Collections.emptyList() : records);
    post(executor, cancellationSignal, () -> endpointCallback.onAnswer(endpoint, rcode));
  }

  private void deliverAddresses(
      String key,
      boolean wantIpv4,
      boolean wantIpv6,
      Executor executor,
      @Nullable CancellationSignal cancellationSignal,
      Callback<? super List<InetAddress>> callback) {
    DnsError error = errors.get(key);
    if (error != null) {
      DnsException exception = error.toException();
      post(executor, cancellationSignal, () -> callback.onError(exception));
      return;
    }
    List<InetAddress> addresses = lookup(key);
    // DnsResolver.InetAddressAnswerAccumulator reports an empty NXDOMAIN answer as
    // onAnswer(emptyList, rcode), and an empty NOERROR answer as onAnswer(emptyList, 0).
    int rcode = addresses == null ? RCODE_NXDOMAIN : RCODE_NOERROR;
    List<InetAddress> answer = new ArrayList<>();
    if (addresses != null) {
      for (InetAddress address : addresses) {
        if ((wantIpv4 && address instanceof Inet4Address)
            || (wantIpv6 && address instanceof Inet6Address)) {
          answer.add(address);
        }
      }
    }
    post(executor, cancellationSignal, () -> callback.onAnswer(answer, rcode));
  }

  private void deliverPacket(
      Question question,
      Executor executor,
      @Nullable CancellationSignal cancellationSignal,
      Callback<? super byte[]> callback) {
    DnsError error = errors.get(question.key);
    if (error != null) {
      DnsException exception = error.toException();
      post(executor, cancellationSignal, () -> callback.onError(exception));
      return;
    }
    boolean addressQuestion =
        question.nsClass == DnsResolver.CLASS_IN
            && (question.nsType == DnsResolver.TYPE_A || question.nsType == DnsResolver.TYPE_AAAA);
    List<InetAddress> addresses;
    if (!addressQuestion && !isHermetic() && lookupSetState(question.key) == null) {
      // Only A and AAAA can be answered from the host, and no real query is sent for other types.
      addresses = Collections.emptyList();
    } else {
      addresses = lookup(question.key);
    }
    int rcode = addresses == null ? RCODE_NXDOMAIN : RCODE_NOERROR;
    List<InetAddress> answer = new ArrayList<>();
    if (addresses != null && question.nsClass == DnsResolver.CLASS_IN) {
      for (InetAddress address : addresses) {
        if ((question.nsType == DnsResolver.TYPE_A && address instanceof Inet4Address)
            || (question.nsType == DnsResolver.TYPE_AAAA && address instanceof Inet6Address)) {
          answer.add(address);
        }
      }
    }
    byte[] response = question.response(rcode, answer);
    post(executor, cancellationSignal, () -> callback.onAnswer(response, rcode));
  }

  /**
   * Returns the addresses for {@code key}, from the state set on this shadow or else from the host,
   * or null if it is unknown (NXDOMAIN).
   */
  @Nullable
  private static List<InetAddress> lookup(String key) {
    List<InetAddress> addresses = lookupSetState(key);
    if (addresses != null || isHermetic() || key.isEmpty()) {
      return addresses;
    }
    try {
      return Arrays.asList(InetAddress.getAllByName(key));
    } catch (UnknownHostException e) {
      return null;
    }
  }

  /** Returns the addresses for {@code key} from the state set on this shadow, or null. */
  @Nullable
  private static List<InetAddress> lookupSetState(String key) {
    List<InetAddress> addresses = answers.get(key);
    if (addresses == null && httpsAnswers.containsKey(key)) {
      return Collections.emptyList();
    }
    if (addresses == null && LOCALHOST.equals(key)) {
      // DnsResolver.LOCALHOST_V4 and LOCALHOST_V6, which SDK 37+ answers for localhost.
      addresses = new ArrayList<>();
      addresses.add(loopback(new byte[] {127, 0, 0, 1}));
      byte[] v6 = new byte[16];
      v6[15] = 1;
      addresses.add(loopback(v6));
    }
    return addresses;
  }

  /**
   * Mirrors DnsResolver's delivery: the result reaches the resolver's looper, which runs the
   * caller's executor; the cancellation check happens inside the executor, as in
   * DnsResolver#registerFDListener and DnsResolver#handleLocalhostQuery.
   */
  private void post(
      Executor executor, @Nullable CancellationSignal cancellationSignal, Runnable delivery) {
    new Handler(looper())
        .post(() ->
            executor.execute(() -> {
              if (!isCanceled(cancellationSignal)) {
                delivery.run();
              }
            }));
  }

  private Looper looper() {
    if (RuntimeEnvironment.getApiLevel() >= CINNAMON_BUN) {
      Looper looper = reflector(DnsResolverReflector.class, realObject).getLooper();
      if (looper != null) {
        return looper;
      }
    }
    return Looper.getMainLooper();
  }

  private static boolean isHermetic() {
    return Boolean.getBoolean(HERMETIC_PROPERTY);
  }

  private static boolean isCanceled(@Nullable CancellationSignal cancellationSignal) {
    return cancellationSignal != null && cancellationSignal.isCanceled();
  }

  private static DnsException invalidQuery() {
    return newDnsException(
        DnsResolver.ERROR_SYSTEM, new ErrnoException("resNetworkResult", OsConstants.EINVAL));
  }

  private static DnsException newDnsException(int code, @Nullable Throwable cause) {
    return reflector(DnsExceptionReflector.class).newDnsException(code, cause);
  }

  private static InetAddress loopback(byte[] address) {
    try {
      return InetAddress.getByAddress(LOCALHOST, address);
    } catch (UnknownHostException e) {
      throw new IllegalStateException(e);
    }
  }

  private static String normalize(String hostname) {
    String key = hostname.toLowerCase(Locale.ROOT);
    return key.endsWith(".") ? key.substring(0, key.length() - 1) : key;
  }

  private static final class DnsError {
    final int code;
    @Nullable final Throwable cause;

    DnsError(int code, @Nullable Throwable cause) {
      this.code = code;
      this.cause = cause;
    }

    DnsException toException() {
      return newDnsException(code, cause);
    }
  }

  /** One DNS question, kept in wire format so that the response echoes it byte for byte. */
  private static final class Question {
    private static final int HEADER_LENGTH = 12;
    private static final int FLAG_RESPONSE = 0x8000;
    private static final int FLAG_RECURSION_DESIRED = 0x0100;
    private static final int FLAG_RECURSION_AVAILABLE = 0x0080;
    private static final int POINTER_TO_QUESTION = 0xc000 | HEADER_LENGTH;

    final int id;
    final boolean recursionDesired;
    final byte[] wire;
    final String key;
    final int nsClass;
    final int nsType;

    private Question(
        int id, boolean recursionDesired, byte[] wire, String key, int nsClass, int nsType) {
      this.id = id;
      this.recursionDesired = recursionDesired;
      this.wire = wire;
      this.key = key;
      this.nsClass = nsClass;
      this.nsType = nsType;
    }

    /** Encodes a question for {@code domain}, or returns null if a label is not encodable. */
    @Nullable
    static Question of(int id, String domain, int nsClass, int nsType) {
      String key = normalize(domain);
      ByteArrayOutputStream wire = new ByteArrayOutputStream();
      if (!key.isEmpty()) {
        for (String label : key.split("\\.", -1)) {
          byte[] bytes = label.getBytes(StandardCharsets.US_ASCII);
          if (bytes.length == 0 || bytes.length > 63) {
            return null;
          }
          wire.write(bytes.length);
          wire.write(bytes, 0, bytes.length);
        }
      }
      wire.write(0);
      writeShort(wire, nsType);
      writeShort(wire, nsClass);
      return new Question(id & 0xffff, true, wire.toByteArray(), key, nsClass, nsType);
    }

    /** Parses the id and first question of a DNS query, or returns null if it is malformed. */
    @Nullable
    static Question parse(byte[] query) {
      if (query == null || query.length < HEADER_LENGTH || readShort(query, 4) < 1) {
        return null;
      }
      StringBuilder name = new StringBuilder();
      int offset = HEADER_LENGTH;
      while (true) {
        if (offset >= query.length) {
          return null;
        }
        int length = query[offset++] & 0xff;
        if (length == 0) {
          break;
        }
        if (length > 63 || offset + length > query.length) {
          return null;
        }
        if (name.length() > 0) {
          name.append('.');
        }
        name.append(new String(query, offset, length, StandardCharsets.ISO_8859_1));
        offset += length;
      }
      if (offset + 4 > query.length) {
        return null;
      }
      byte[] wire = new byte[offset + 4 - HEADER_LENGTH];
      System.arraycopy(query, HEADER_LENGTH, wire, 0, wire.length);
      return new Question(
          readShort(query, 0),
          (readShort(query, 2) & FLAG_RECURSION_DESIRED) != 0,
          wire,
          normalize(name.toString()),
          readShort(query, offset + 2),
          readShort(query, offset));
    }

    /** Encodes a response with this question, {@code rcode} and A or AAAA answer records. */
    byte[] response(int rcode, List<InetAddress> answer) {
      ByteArrayOutputStream out = new ByteArrayOutputStream();
      writeShort(out, id);
      writeShort(
          out,
          FLAG_RESPONSE
              | (recursionDesired ? FLAG_RECURSION_DESIRED : 0)
              | FLAG_RECURSION_AVAILABLE
              | (rcode & 0xf));
      writeShort(out, 1); // QDCOUNT
      writeShort(out, answer.size()); // ANCOUNT
      writeShort(out, 0); // NSCOUNT
      writeShort(out, 0); // ARCOUNT
      out.write(wire, 0, wire.length);
      for (InetAddress address : answer) {
        byte[] data = address.getAddress();
        writeShort(out, POINTER_TO_QUESTION);
        writeShort(out, nsType);
        writeShort(out, nsClass);
        writeShort(out, TTL_SECONDS >>> 16);
        writeShort(out, TTL_SECONDS);
        writeShort(out, data.length);
        out.write(data, 0, data.length);
      }
      return out.toByteArray();
    }

    private static int readShort(byte[] bytes, int offset) {
      return ((bytes[offset] & 0xff) << 8) | (bytes[offset + 1] & 0xff);
    }

    private static void writeShort(ByteArrayOutputStream out, int value) {
      out.write((value >>> 8) & 0xff);
      out.write(value & 0xff);
    }
  }

  /**
   * The contents of one HTTPS resource record (RFC 9460), for {@link #setHttpsAnswer}. Only the
   * parameters set on the builder are in the record.
   */
  public static final class HttpsRecordData {
    private final int priority;
    private final String targetName;
    private final List<String> alpnIds;
    private final int port;
    private final List<InetAddress> ipv4Hints;
    @Nullable private final byte[] echConfigList;
    private final List<InetAddress> ipv6Hints;

    private HttpsRecordData(Builder builder) {
      this.priority = builder.priority;
      this.targetName = builder.targetName;
      this.alpnIds = Collections.unmodifiableList(new ArrayList<>(builder.alpnIds));
      this.port = builder.port;
      this.ipv4Hints = Collections.unmodifiableList(new ArrayList<>(builder.ipv4Hints));
      this.echConfigList = builder.echConfigList == null ? null : builder.echConfigList.clone();
      this.ipv6Hints = Collections.unmodifiableList(new ArrayList<>(builder.ipv6Hints));
    }

    /** Returns a builder for a service-mode record with priority 1 and target name ".". */
    public static Builder newBuilder() {
      return new Builder();
    }

    /** Builds {@link HttpsRecordData}. */
    public static final class Builder {
      private int priority = 1;
      private String targetName = ".";
      private List<String> alpnIds = new ArrayList<>();
      private int port = -1;
      private List<InetAddress> ipv4Hints = new ArrayList<>();
      @Nullable private byte[] echConfigList;
      private List<InetAddress> ipv6Hints = new ArrayList<>();

      private Builder() {}

      /** Sets the SvcPriority; 0 makes an alias-mode record. The default is 1. */
      public Builder setPriority(int priority) {
        this.priority = priority;
        return this;
      }

      /** Sets the TargetName; "." (the default) means the owner name. */
      public Builder setTargetName(String targetName) {
        this.targetName = targetName;
        return this;
      }

      /** Sets the {@code alpn} parameter, such as {@code "h2"} and {@code "h3"}. */
      public Builder setAlpnIds(List<String> alpnIds) {
        this.alpnIds = new ArrayList<>(alpnIds);
        return this;
      }

      /** Sets the {@code port} parameter. */
      public Builder setPort(int port) {
        this.port = port;
        return this;
      }

      /** Sets the {@code ipv4hint} parameter. Every address must be an {@link Inet4Address}. */
      public Builder setIpv4Hints(List<InetAddress> ipv4Hints) {
        for (InetAddress address : ipv4Hints) {
          if (!(address instanceof Inet4Address)) {
            throw new IllegalArgumentException("Not an IPv4 address: " + address);
          }
        }
        this.ipv4Hints = new ArrayList<>(ipv4Hints);
        return this;
      }

      /** Sets the {@code ech} parameter to an encoded ECHConfigList. */
      public Builder setEchConfigList(byte[] echConfigList) {
        this.echConfigList = echConfigList.clone();
        return this;
      }

      /** Sets the {@code ipv6hint} parameter. Every address must be an {@link Inet6Address}. */
      public Builder setIpv6Hints(List<InetAddress> ipv6Hints) {
        for (InetAddress address : ipv6Hints) {
          if (!(address instanceof Inet6Address)) {
            throw new IllegalArgumentException("Not an IPv6 address: " + address);
          }
        }
        this.ipv6Hints = new ArrayList<>(ipv6Hints);
        return this;
      }

      /** Returns the record. */
      public HttpsRecordData build() {
        return new HttpsRecordData(this);
      }
    }

    /** Encodes this as a complete resource record in wire format, owned by {@code ownerName}. */
    private byte[] toWire(String ownerName) {
      ByteArrayOutputStream rdata = new ByteArrayOutputStream();
      Question.writeShort(rdata, priority);
      writeName(rdata, targetName);
      // SvcParams in increasing key order, as RFC 9460 requires.
      if (!alpnIds.isEmpty()) {
        ByteArrayOutputStream value = new ByteArrayOutputStream();
        for (String alpnId : alpnIds) {
          byte[] bytes = alpnId.getBytes(StandardCharsets.US_ASCII);
          value.write(bytes.length);
          value.write(bytes, 0, bytes.length);
        }
        writeParam(rdata, SVC_PARAM_ALPN, value.toByteArray());
      }
      if (port >= 0) {
        writeParam(rdata, SVC_PARAM_PORT, new byte[] {(byte) (port >>> 8), (byte) port});
      }
      if (!ipv4Hints.isEmpty()) {
        writeParam(rdata, SVC_PARAM_IPV4HINT, concatAddresses(ipv4Hints));
      }
      if (echConfigList != null) {
        writeParam(rdata, SVC_PARAM_ECH, echConfigList);
      }
      if (!ipv6Hints.isEmpty()) {
        writeParam(rdata, SVC_PARAM_IPV6HINT, concatAddresses(ipv6Hints));
      }
      ByteArrayOutputStream record = new ByteArrayOutputStream();
      writeName(record, ownerName);
      Question.writeShort(record, TYPE_HTTPS);
      Question.writeShort(record, DnsResolver.CLASS_IN);
      Question.writeShort(record, TTL_SECONDS >>> 16);
      Question.writeShort(record, TTL_SECONDS);
      Question.writeShort(record, rdata.size());
      byte[] data = rdata.toByteArray();
      record.write(data, 0, data.length);
      return record.toByteArray();
    }

    private static final int TYPE_HTTPS = 65;
    private static final int SVC_PARAM_ALPN = 1;
    private static final int SVC_PARAM_PORT = 3;
    private static final int SVC_PARAM_IPV4HINT = 4;
    private static final int SVC_PARAM_ECH = 5;
    private static final int SVC_PARAM_IPV6HINT = 6;

    private static void writeParam(ByteArrayOutputStream out, int key, byte[] value) {
      Question.writeShort(out, key);
      Question.writeShort(out, value.length);
      out.write(value, 0, value.length);
    }

    private static byte[] concatAddresses(List<InetAddress> addresses) {
      ByteArrayOutputStream out = new ByteArrayOutputStream();
      for (InetAddress address : addresses) {
        byte[] bytes = address.getAddress();
        out.write(bytes, 0, bytes.length);
      }
      return out.toByteArray();
    }

    private static void writeName(ByteArrayOutputStream out, String name) {
      String key = normalize(name);
      if (!key.isEmpty()) {
        for (String label : key.split("\\.", -1)) {
          byte[] bytes = label.getBytes(StandardCharsets.US_ASCII);
          if (bytes.length == 0 || bytes.length > 63) {
            throw new IllegalArgumentException("Invalid DNS name: " + name);
          }
          out.write(bytes.length);
          out.write(bytes, 0, bytes.length);
        }
      }
      out.write(0);
    }
  }

  /**
   * Builds {@code android.net.dns.HttpsEndpoint} results. It is kept apart so that the shadow loads
   * on SDKs without these classes.
   */
  private static final class HttpsEndpoints {
    private static final int SECTION_ANSWER = 1;

    static Object create(
        @Nullable Network network,
        String ownerName,
        List<InetAddress> addresses,
        List<HttpsRecordData> records) {
      List<HttpsRecordData> sorted = new ArrayList<>(records);
      Collections.sort(sorted, (a, b) -> Integer.compare(a.priority, b.priority));
      // An empty LinkProperties makes HttpsRecord's RFC 6724 sort of its hints open no sockets.
      LinkProperties linkProperties = new LinkProperties();
      List<Object> httpsRecords = new ArrayList<>();
      Set<InetAddress> allAddresses = new LinkedHashSet<>(addresses);
      for (HttpsRecordData record : sorted) {
        Object dnsHttpsRecord =
            reflector(DnsHttpsRecordReflector.class)
                .newDnsHttpsRecord(SECTION_ANSWER, ByteBuffer.wrap(record.toWire(ownerName)));
        httpsRecords.add(
            reflector(HttpsRecordReflector.class)
                .newHttpsRecord(network, linkProperties, dnsHttpsRecord));
        allAddresses.addAll(record.ipv4Hints);
        allAddresses.addAll(record.ipv6Hints);
      }
      // HttpsEndpoint's constructor sorts the addresses by RFC 6724 with real sockets, so the
      // fields are set directly.
      Object endpoint = Shadow.newInstanceOf(HTTPS_ENDPOINT);
      HttpsEndpointReflector endpointReflector = reflector(HttpsEndpointReflector.class, endpoint);
      endpointReflector.setHttpsRecords(httpsRecords);
      endpointReflector.setIpAddresses(new ArrayList<>(allAddresses));
      return endpoint;
    }
  }

  private static final String HTTPS_ENDPOINT = "android.net.dns.HttpsEndpoint";
  private static final String DNS_HTTPS_RECORD =
      "android.net.connectivity.com.android.net.module.util.DnsHttpsRecord";

  @ForType(className = DNS_HTTPS_RECORD)
  private interface DnsHttpsRecordReflector {
    @Constructor
    Object newDnsHttpsRecord(int section, ByteBuffer buffer);
  }

  @ForType(className = "android.net.dns.HttpsRecord")
  private interface HttpsRecordReflector {
    @Constructor
    Object newHttpsRecord(
        Network network,
        LinkProperties linkProperties,
        @WithType(DNS_HTTPS_RECORD) Object dnsHttpsRecord);
  }

  @ForType(className = HTTPS_ENDPOINT)
  private interface HttpsEndpointReflector {
    @Accessor("mHttpsRecords")
    void setHttpsRecords(List<Object> httpsRecords);

    @Accessor("mIpAddresses")
    void setIpAddresses(List<InetAddress> ipAddresses);
  }

  @ForType(DnsResolver.class)
  private interface DnsResolverReflector {
    @Accessor("mLooper")
    Looper getLooper();
  }

  @ForType(DnsException.class)
  private interface DnsExceptionReflector {
    @Constructor
    DnsException newDnsException(int code, Throwable cause);
  }
}
