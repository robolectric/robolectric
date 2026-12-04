package org.robolectric.shadows;

import static android.os.Build.VERSION_CODES.BAKLAVA;
import static android.os.Build.VERSION_CODES.VANILLA_ICE_CREAM;
import static com.google.common.base.Preconditions.checkState;
import static org.robolectric.RuntimeEnvironment.getApiLevel;
import static org.robolectric.shadows.ShadowPausedLooper.shadowMsg;
import static org.robolectric.util.reflector.Reflector.reflector;

import android.os.Looper;
import android.os.Message;
import android.os.MessageQueue;
import android.os.MessageQueue.IdleHandler;
import android.os.SystemClock;
import com.google.errorprone.annotations.concurrent.GuardedBy;
import java.util.ArrayList;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicReference;
import org.robolectric.annotation.Filter;
import org.robolectric.annotation.Filter.Order;
import org.robolectric.annotation.Implementation;
import org.robolectric.annotation.Implements;
import org.robolectric.annotation.LooperMode;
import org.robolectric.annotation.RealObject;
import org.robolectric.res.android.NativeObjRegistry;
import org.robolectric.shadow.api.Shadow;
import org.robolectric.shadows.ShadowMessage.MessageReflector;
import org.robolectric.util.Scheduler;
import org.robolectric.util.reflector.Accessor;
import org.robolectric.util.reflector.Direct;
import org.robolectric.util.reflector.ForType;

/**
 * The shadow {@link} MessageQueue} for {@link LooperMode.Mode#PAUSED}
 *
 * <p>This class should not be referenced directly. Use {@link ShadowMessageQueue} instead.
 */
@SuppressWarnings("SynchronizeOnNonFinalField")
@Implements(value = MessageQueue.class, isInAndroidSdk = false)
public class ShadowPausedMessageQueue extends ShadowMessageQueue {

  @RealObject private MessageQueue realQueue;

  // just use this class as the native object
  private static final NativeObjRegistry<ShadowPausedMessageQueue> nativeQueueRegistry =
      new NativeObjRegistry<>(ShadowPausedMessageQueue.class);
  private ShadowPausedSystemClock.Listener clockListener;
  private final AtomicReference<Throwable> uncaughtExceptionRef = new AtomicReference<>(null);

  private final Object poller = new Object();

  @GuardedBy("poller")
  private boolean pendingWake;

  @GuardedBy("poller")
  private boolean isPolling = false;

  @GuardedBy("poller")
  private long pollTimeout = Long.MAX_VALUE;

  private final AtomicReference<QueueListener> queueListenerRef = new AtomicReference<>(null);

  private interface QueueListener {

    /** Called when there is a new executable message available. */
    void onExecutableMsg();
  }

  // shadow constructor instead of nativeInit because nativeInit signature has changed across SDK
  // versions
  @Filter(order = Order.AFTER)
  protected void __constructor__(boolean quitAllowed) {
    long ptr = nativeQueueRegistry.register(this);
    reflector(MessageQueueReflector.class, realQueue).setPtr(ptr);
    if (ShadowLooper.looperMode() != LooperMode.Mode.RUNNING) {
      clockListener =
          advancedBy -> {
            synchronized (poller) {
              if (isPolling) {
                pollTimeout -= advancedBy.toMillis();
                // only wake up the Looper thread if needed to reduce contention if many
                // Looper threads are active
                if (pollTimeout <= 0) {
                  nativeWake(ptr);
                }
              } else {
                // There can be a race condition between the clock advances and a new delayed
                // message getting posted.
                // To protect against this, ensure the next call to nativePollOnce does not block.
                // In the worst case this will just result in an extra no-op loopOnce for the Looper
                // thread
                pendingWake = true;
              }
            }
            updateListener();
          };

      ShadowPausedSystemClock.addStaticListener(clockListener);
    }
  }

  @Implementation
  protected static void nativeDestroy(long ptr) {
    ShadowPausedMessageQueue q = nativeQueueRegistry.unregister(ptr);
    if (q.clockListener != null) {
      ShadowPausedSystemClock.removeListener(q.clockListener);
    }
  }

  @Implementation
  protected void nativePollOnce(long ptr, int timeoutMillis) {
    synchronized (poller) {
      isPolling = true;
      try {
        if (pendingWake) {
          // Calling with pending wake returns immediately
        } else if (timeoutMillis == 0) {
          // Calling epoll_wait() with 0 returns immediately
        } else if (timeoutMillis > 0 && ShadowLooper.looperMode() == LooperMode.Mode.RUNNING) {
          long deadlineNanos = System.nanoTime() + TimeUnit.MILLISECONDS.toNanos(timeoutMillis);
          long remainingNanos = deadlineNanos - System.nanoTime();
          while (!pendingWake && remainingNanos > 0) {
            long remainingMillis = TimeUnit.NANOSECONDS.toMillis(remainingNanos);
            int nanos = (int) (remainingNanos - TimeUnit.MILLISECONDS.toNanos(remainingMillis));
            poller.wait(remainingMillis, nanos);
            remainingNanos = deadlineNanos - System.nanoTime();
          }
        } else {
          // store timeout so ClockListener can notify when clock
          // advances sufficiently
          pollTimeout = timeoutMillis;
          while (!pendingWake) {
            poller.wait();
          }
        }
      } catch (InterruptedException e) {
        Thread.currentThread().interrupt();
      }
      pollTimeout = Long.MAX_VALUE;
      isPolling = false;
      pendingWake = false;
    }
  }

  @Implementation
  protected static void nativeWake(long ptr) {
    MessageQueue realQueue = nativeQueueRegistry.getNativeObject(ptr).realQueue;
    ShadowPausedMessageQueue shadowPausedMessageQueue = Shadow.extract(realQueue);
    synchronized (shadowPausedMessageQueue.poller) {
      shadowPausedMessageQueue.pendingWake = true;
      shadowPausedMessageQueue.poller.notifyAll();
    }
  }

  @Implementation
  protected static boolean nativeIsPolling(long ptr) {
    ShadowPausedMessageQueue sq = nativeQueueRegistry.getNativeObject(ptr);
    synchronized (sq.poller) {
      return sq.isPolling;
    }
  }

  /** Exposes the API23+_isIdle method to older platforms */
  @Implementation
  public boolean isIdle() {
    return reflector(MessageQueueReflector.class, realQueue).isIdle();
  }

  @Implementation
  protected boolean enqueueMessage(Message msg, long when) {
    checkQueueState();
    boolean result = reflector(MessageQueueReflector.class, realQueue).enqueueMessage(msg, when);
    if (result) {
      updateListener();
    }
    return result;
  }

  void poll(long timeout) {
    checkState(
        Looper.myLooper() == Looper.getMainLooper() && Looper.myLooper().getQueue() == realQueue);
    // need to add a listener before checking executable messages, to avoid race condition where
    // message gets
    // posted immediately after checking state
    //
    // NOTE: Intentionally do NOT wrap this wait in a `while (!hasExecutableMsg())` retry loop.
    // Per ShadowPausedLooper.poll's documented contract, poll() is NOT guaranteed to leave the
    // queue non-idle upon returning (for example, if woken when a non-executable delayed message
    // or a message behind a sync barrier is enqueued); callers are expected to poll in their own
    // condition loop when needed.
    CountDownLatch latch = new CountDownLatch(1);
    queueListenerRef.set(latch::countDown);
    try {
      if (!hasExecutableMsg()) {
        try {
          latch.await(getPollTimeoutMs(timeout), TimeUnit.MILLISECONDS);
        } catch (InterruptedException e) {
          // Fall through and unblock with no messages.
        }
      }
    } finally {
      queueListenerRef.set(null);
    }
  }

  private long getPollTimeoutMs(long timeout) {
    // A timeout of 0 means wait indefinitely.
    long timeoutMs = timeout == 0 ? Long.MAX_VALUE : timeout;
    if (ShadowLooper.looperMode() == LooperMode.Mode.RUNNING) {
      Long nextWhen = peekNextExecutableWhen();
      if (nextWhen != null) {
        long remainingTimeMs = nextWhen - SystemClock.uptimeMillis();
        return Math.min(timeoutMs, remainingTimeMs);
      }
    }
    return timeoutMs;
  }

  private void updateListener() {
    QueueListener listener = queueListenerRef.get();
    if (listener != null) {
      listener.onExecutableMsg();
    }
  }

  /**
   * Return true if there is an executable Message currently available for execution.
   *
   * <p>It is the caller's responsibility to ensure this does not race with the Looper thread
   * calling next. Thus it should only be called on the Looper thread, or when its known the Looper
   * thread is blocked (such as from poll())
   */
  private boolean hasExecutableMsg() {
    Long when = peekNextExecutableWhen();
    return when != null && when <= SystemClock.uptimeMillis();
  }

  private Long peekNextExecutableWhen() {
    if (getApiLevel() > BAKLAVA) {
      return reflector(MessageQueueReflector.class, realQueue).peekWhenForTest();
    } else {
      synchronized (realQueue) {
        Message msg = getMessages();
        if (msg != null && msg.getTarget() == null) {
          // Stalled by a barrier.  Find the next asynchronous message in the queue.
          do {
            msg = reflector(MessageReflector.class, msg).getNext();
          } while (msg != null && !msg.isAsynchronous());
        }
        return msg != null ? shadowMsg(msg).getWhen() : null;
      }
    }
  }

  Message getMessages() {
    return reflector(MessageQueueReflector.class, realQueue).getMessages();
  }

  @Implementation
  protected boolean isPolling() {
    synchronized (poller) {
      return isPolling;
    }
  }

  @Filter(order = Order.AFTER)
  protected void quit(boolean allowed) {
    if (clockListener != null) {
      ShadowPausedSystemClock.removeListener(clockListener);
    }
  }

  @Filter(order = Order.AFTER)
  protected void removeSyncBarrier(int token) {
    updateListener();
  }

  static long convertWhenToScheduledTime(long when) {
    // in some situations, when can be 0 or less than uptimeMillis. Always floor it to at least
    // convertWhenToUptime
    if (when < SystemClock.uptimeMillis()) {
      when = SystemClock.uptimeMillis();
    }
    return when;
  }

  /**
   * Internal method to get the number of entries in the MessageQueue.
   *
   * <p>Do not use, will likely be removed in a future release and not supported on SDKs > Baklava
   */
  public int internalGetSize() {
    // The following logic won't work on the new MessageQueue implementation used on SDKs >
    // Baklava.
    checkState(
        getApiLevel() <= BAKLAVA,
        "size() is not supported on SDKs > baklava. Consider using Handler.hasMessages or"
            + " hasCallbacks instead");
    int count = 0;
    synchronized (realQueue) {
      Message next = getMessages();
      while (next != null) {
        if (next.getTarget() != null) {
          count++;
        }
        next = shadowOfMsg(next).internalGetNext();
      }
    }
    return count;
  }

  // TODO: reconsider exposing this as a public API. Only ShadowPausedLooper needs to access this,
  // so it should be package private
  @Override
  public void reset() {
    MessageQueueReflector msgQueue = reflector(MessageQueueReflector.class, realQueue);
    setUncaughtException(null);
    if (getApiLevel() > BAKLAVA) {
      msgQueue.resetForTest();
    } else {
      synchronized (realQueue) {
        Message msg = getMessages();
        while (msg != null) {
          Message next = shadowOfMsg(msg).internalGetNext();
          shadowOfMsg(msg).recycleUnchecked();
          msg = next;
        }
        reflector(MessageQueueReflector.class, realQueue).setMessages(null);
        if (getApiLevel() >= VANILLA_ICE_CREAM) {
          reflector(MessageQueueReflector.class, realQueue).setLast(null);
          reflector(MessageQueueReflector.class, realQueue).setAsyncMessageCount(0);
        }

        msgQueue.setIdleHandlers(new ArrayList<>());
        msgQueue.setNextBarrierToken(0);
      }
    }
  }

  private static ShadowPausedMessage shadowOfMsg(Message head) {
    return Shadow.extract(head);
  }

  @Override
  public Scheduler getScheduler() {
    throw new UnsupportedOperationException("Not supported in PAUSED LooperMode.");
  }

  @Override
  public void setScheduler(Scheduler scheduler) {
    throw new UnsupportedOperationException("Not supported in PAUSED LooperMode.");
  }

  // intentionally do not support direct access to MessageQueue internals

  @Override
  public Message getHead() {
    throw new UnsupportedOperationException("Not supported in PAUSED LooperMode.");
  }

  @Override
  public void setHead(Message msg) {
    throw new UnsupportedOperationException("Not supported in PAUSED LooperMode.");
  }

  /**
   * Retrieves a copy of the current list of idle handlers. Idle handlers are read with
   * synchronization on the queue's idle-handler lock.
   */
  ArrayList<IdleHandler> getIdleHandlersCopy() {
    MessageQueueReflector queueReflector = reflector(MessageQueueReflector.class, realQueue);
    Object lock = getApiLevel() > BAKLAVA ? queueReflector.getIdleHandlersLock() : realQueue;
    synchronized (lock) {
      return new ArrayList<>(queueReflector.getIdleHandlers());
    }
  }

  /**
   * Called when an uncaught exception occurred in this message queue's Looper thread.
   *
   * <p>In real android, by default an exception handler is installed which kills the entire process
   * when an uncaught exception occurs. We don't want to do this in robolectric to isolate tests, so
   * instead an uncaught exception puts the message queue into an error state, where any future
   * interaction will rethrow the exception.
   */
  void setUncaughtException(Throwable e) {
    this.uncaughtExceptionRef.set(e);
  }

  void checkQueueState() {
    Throwable uncaughtException = uncaughtExceptionRef.get();
    if (uncaughtException != null) {
      throw new IllegalStateException(
          "Looper thread has died due to an uncaught exception", uncaughtException);
    }
  }

  /** Accessor interface for {@link MessageQueue}'s internals. */
  @ForType(MessageQueue.class)
  private interface MessageQueueReflector {

    @Direct
    boolean enqueueMessage(Message msg, long when);

    @Accessor("mMessages")
    void setMessages(Message msg);

    @Accessor("mMessages")
    Message getMessages();

    @Accessor("mIdleHandlers")
    void setIdleHandlers(ArrayList<IdleHandler> list);

    @Accessor("mIdleHandlers")
    ArrayList<IdleHandler> getIdleHandlers();

    @Accessor("mNextBarrierToken")
    void setNextBarrierToken(int token);

    @Accessor("mPtr")
    void setPtr(long ptr);

    @Accessor("mLast")
    void setLast(Message msg);

    @Accessor("mAsyncMessageCount")
    void setAsyncMessageCount(int asyncMessageCount);

    @Direct
    boolean isIdle();

    // only available on > Baklava
    @Accessor("mIdleHandlersLock")
    Object getIdleHandlersLock();

    @Direct
    void resetForTest();

    @Direct
    Long peekWhenForTest();
  }
}
