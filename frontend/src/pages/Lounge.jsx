import { useCallback, useEffect, useMemo, useRef, useState } from 'react';
import { useNavigate, useParams } from 'react-router-dom';
import { api } from '../api';
import { useAuth } from '../auth';
import Topbar from '../components/Topbar';
import { LoungeSocket } from '../ws';
import {
  Empty,
  Field,
  Modal,
  Sparkline,
  Spinner,
  Toast,
  fmt,
  fmtTime,
  roleLabel,
  sentimentClass,
  statusClass,
  timeAgo
} from '../lib/ui';

const REACTIONS = ['🔥', '❤️', '😂', '👏'];

function SentimentMeter({ sentiment }) {
  const value = sentiment?.score ?? 0;
  const positive = sentiment?.positiveShare ?? 0;
  const negative = sentiment?.negativeShare ?? 0;
  return (
    <div className="sentiment-card">
      <div className="sentiment-head">
        <span>Room sentiment</span>
        <span className={`sentiment-badge ${sentimentClass(sentiment?.bucket)}`}>
          {sentiment?.bucket || 'neutral'} · {fmt(value * 100)}
        </span>
      </div>
      <div className="sentiment-bar">
        <div className="sentiment-fill" style={{ width: `${Math.max(0, Math.min(100, (value + 1) * 50))}%` }} />
      </div>
      <div className="sentiment-legend">
        <span>{fmt(positive * 100)}% positive</span>
        <span>{fmt(negative * 100)}% negative</span>
        <span>{sentiment?.sampleSize ?? 0} samples / {sentiment?.windowSeconds ?? 0}s</span>
      </div>
    </div>
  );
}

function AiFeedItem({ item, tracks }) {
  if (item.kind === 'segue') {
    const selected = tracks.find((track) => track.id === item.selectedTrackId);
    return (
      <div className="ai-item segue">
        <div className="ai-item-head">
          <span className="ai-spark">✦</span>
          <strong>Transition suggestion</strong>
          <span className="muted small">{selected?.title || item.selectedTrackId}</span>
        </div>
        <p>{item.transitionScript}</p>
        <div className="chip-row">
          <span className="chip key">{selected?.acoustic?.camelotKey || '—'}</span>
          <span className="chip">{fmt(item.matchReason?.bpmDeltaPct, 1)}% BPM</span>
          <span className="chip">{item.matchReason?.camelotRelation || '—'}</span>
          <span className="chip">energy fit {fmt(item.matchReason?.energyFit * 100)}%</span>
        </div>
      </div>
    );
  }

  const body = item.answer || item.text || item.body || '';
  return (
    <div className={`ai-item ${item.kind === 'answer' ? 'answer' : 'announcement'}`}>
      <div className="ai-item-head">
        <span className="ai-spark">✦</span>
        <strong>{item.kind === 'answer' ? 'AI DJ answer' : 'AI DJ'}</strong>
        {item.generatedAt && <span className="muted small">{timeAgo(new Date(item.generatedAt).getTime())}</span>}
      </div>
      <p>{body}</p>
      {item.citations?.length > 0 && (
        <div className="citations">
          {item.citations.map((citation, index) => (
            <div className="citation" key={`${citation.id}-${index}`}>
              <span className="citation-type">{citation.type}</span>
              <span>{citation.text}</span>
              {citation.sourceRef && <em>{citation.sourceRef}</em>}
            </div>
          ))}
        </div>
      )}
    </div>
  );
}

function ChatMessage({ message, mine, onReact }) {
  const ai = message.msgType === 'ai_answer' || message.msgType === 'dj_announcement';
  return (
    <div className={`chat-msg ${mine ? 'mine' : ''} ${ai ? 'ai' : ''}`}>
      <div className="chat-meta">
        <span className={`sentiment-dot ${sentimentClass(message.sentimentBucket)}`} />
        <strong>{message.displayName || (ai ? 'AI DJ' : 'Guest')}</strong>
        <span>{timeAgo(message.createdAt)}</span>
        {!ai && <span className={`sentiment-label ${sentimentClass(message.sentimentBucket)}`}>{message.sentimentBucket}</span>}
      </div>
      <div className="chat-body">{message.body}</div>
      <div className="reactions">
        {(message.reactions || []).map((reaction) => (
          <span className="reaction" key={reaction.emoji}>
            {reaction.emoji} {reaction.count}
          </span>
        ))}
        {REACTIONS.map((emoji) => (
          <button
            key={emoji}
            className="reaction-add"
            onClick={() => onReact(message.id, emoji)}
            title={`React ${emoji}`}
            type="button"
          >
            {emoji}
          </button>
        ))}
      </div>
    </div>
  );
}

function AnalyticsContent({ analytics }) {
  if (!analytics) return <Spinner label="Crunching the room…" />;
  const metrics = [
    ['Peak listeners', analytics.peakParticipants],
    ['Chat messages', analytics.chatMessages],
    ['Votes', analytics.votes],
    ['Queue adds', analytics.queueAdds],
    ['Segues', analytics.segues],
    ['Battles', analytics.battlesCount],
    ['AI questions', analytics.aiQuestionsAsked],
    ['Avg sentiment', fmt(analytics.averageSentiment * 100)]
  ];
  return (
    <div className="analytics">
      <div className="analytics-head">
        <div>
          <div className="eyebrow">{analytics.vibeProfile}</div>
          <h3>{analytics.status} · {fmtTime(analytics.durationSeconds)}</h3>
        </div>
        <span className={`status-pill ${statusClass(analytics.status)}`}>{analytics.status}</span>
      </div>
      <div className="analytics-grid">
        {metrics.map(([label, value]) => (
          <div className="analytics-stat" key={label}>
            <span className="stat-value">{value ?? 0}</span>
            <span className="stat-label">{label}</span>
          </div>
        ))}
      </div>
      <div className="analytics-chart">
        <div className="card-head">
          <h4>Sentiment timeline</h4>
          <span className="muted small">{analytics.sentimentTimeline?.length || 0} points</span>
        </div>
        <Sparkline points={analytics.sentimentTimeline || []} />
      </div>
    </div>
  );
}

export default function Lounge() {
  const { loungeId } = useParams();
  const { user, token } = useAuth();
  const navigate = useNavigate();

  const [state, setState] = useState(null);
  const [tracks, setTracks] = useState([]);
  const [messages, setMessages] = useState([]);
  const [aiFeed, setAiFeed] = useState([]);
  const [connection, setConnection] = useState('connecting');
  const [latency, setLatency] = useState(null);
  const [toast, setToast] = useState(null);
  const [error, setError] = useState('');
  const [busy, setBusy] = useState('');
  const [selectedTrack, setSelectedTrack] = useState('');
  const [clashTrack, setClashTrack] = useState('');
  const [chatInput, setChatInput] = useState('');
  const [question, setQuestion] = useState('');
  const [aiBusy, setAiBusy] = useState(false);
  const [typing, setTyping] = useState(null);
  const [voted, setVoted] = useState(() => new Set());
  const [analyticsOpen, setAnalyticsOpen] = useState(false);
  const [analytics, setAnalytics] = useState(null);
  const [clock, setClock] = useState(Date.now());
  const [playing, setPlaying] = useState(false);

  const socketRef = useRef(null);
  const audioRef = useRef(null);
  const chatEndRef = useRef(null);
  const refreshTimer = useRef(null);
  const chatRefreshTimer = useRef(null);
  const typingTimer = useRef(null);
  const eventHandlerRef = useRef(null);
  const aiBusyTimer = useRef(null);

  useEffect(() => {
    const tick = setInterval(() => setClock(Date.now()), 1000);
    return () => clearInterval(tick);
  }, []);

  useEffect(() => {
    let cancelled = false;
    (async () => {
      try {
        const [loungeState, catalog, history] = await Promise.all([
          api.lounge(loungeId),
          api.tracks(),
          api.chatHistory(loungeId, 80)
        ]);
        if (cancelled) return;
        setState(loungeState);
        setTracks(catalog);
        setMessages(history);
        setAiFeed(
          history
            .filter((message) => message.msgType === 'ai_answer' || message.msgType === 'dj_announcement')
            .slice(-8)
            .reverse()
            .map((message) => ({
              id: message.id,
              kind: message.msgType === 'ai_answer' ? 'answer' : 'announcement',
              answer: message.body,
              text: message.body,
              generatedAt: message.createdAt
            }))
        );
      } catch (err) {
        if (!cancelled) setError(err.message || 'Could not load the lounge');
      }
    })();
    return () => {
      cancelled = true;
    };
  }, [loungeId]);

  const refreshState = useCallback(async () => {
    try {
      setState(await api.lounge(loungeId));
    } catch (err) {
      if (err.status === 403) setError(err.message);
    }
  }, [loungeId]);

  const refreshChat = useCallback(async () => {
    try {
      setMessages(await api.chatHistory(loungeId, 80));
    } catch {
      // ignore transient history errors
    }
  }, [loungeId]);

  const scheduleRefresh = useCallback(() => {
    clearTimeout(refreshTimer.current);
    refreshTimer.current = setTimeout(refreshState, 120);
  }, [refreshState]);

  const scheduleChatRefresh = useCallback(() => {
    clearTimeout(chatRefreshTimer.current);
    chatRefreshTimer.current = setTimeout(refreshChat, 250);
  }, [refreshChat]);

  const handleEvent = (event, data) => {
    switch (event) {
      case 'lounge.state':
        setState(data);
        break;
      case 'lounge.queue.update':
        setState((current) =>
          current
            ? { ...current, queue: data.queue || [], nowPlaying: data.nowPlaying, version: data.version }
            : current
        );
        break;
      case 'lounge.playback.started':
        scheduleRefresh();
        break;
      case 'lounge.chat.message':
        setMessages((current) => (current.some((message) => message.id === data.id) ? current : [...current, data]));
        break;
      case 'lounge.chat.history':
        setMessages(data || []);
        break;
      case 'lounge.chat.reaction':
        scheduleChatRefresh();
        break;
      case 'lounge.chat.typing':
        if (data?.userId !== user?.id) {
          setTyping(data?.typing ? data : null);
          if (data?.typing) {
            setTimeout(() => setTyping(null), 2800);
          }
        }
        break;
      case 'lounge.sentiment.score':
        setState((current) => (current ? { ...current, sentiment: data } : current));
        break;
      case 'lounge.ai.answer':
        setAiBusy(false);
        clearTimeout(aiBusyTimer.current);
        setAiFeed((current) => [
          { kind: 'answer', id: `answer-${data.generatedAt || Date.now()}`, ...data },
          ...current
        ].slice(0, 24));
        break;
      case 'lounge.ai.dj_announcement':
        setAiFeed((current) => [
          { kind: 'announcement', id: `announcement-${Date.now()}`, ...data },
          ...current
        ].slice(0, 24));
        break;
      case 'lounge.ai.segue':
        setAiFeed((current) => [
          { kind: 'segue', id: `segue-${data.selectedTrackId}-${Date.now()}`, ...data },
          ...current
        ].slice(0, 24));
        break;
      case 'lounge.ended':
        setToast({ message: 'The host ended the room.', tone: 'info' });
        scheduleRefresh();
        break;
      case 'lounge.host.disconnected':
        setToast({ message: 'Host disconnected — the auto-DJ is holding the room.', tone: 'info' });
        scheduleRefresh();
        break;
      case 'lounge.host.reconnected':
        setToast({ message: 'The host is back in the room.', tone: 'success' });
        scheduleRefresh();
        break;
      case 'lounge.settings.update':
        setState((current) => (current ? { ...current, lounge: { ...current.lounge, locked: data.locked } } : current));
        break;
      case 'error':
        setToast({ message: data?.message || 'Action failed', tone: 'error' });
        break;
      case 'lounge.connected':
        break;
      default:
        scheduleRefresh();
        break;
    }
  };

  eventHandlerRef.current = handleEvent;

  useEffect(() => {
    if (!token) return undefined;
    const socket = new LoungeSocket({
      loungeId,
      token,
      onEvent: (event, data) => eventHandlerRef.current?.(event, data),
      onStatus: setConnection,
      onLatency: setLatency
    });
    socketRef.current = socket;
    socket.connect();
    return () => {
      socket.close();
      socketRef.current = null;
    };
  }, [loungeId, token]);

  useEffect(() => {
    chatEndRef.current?.scrollIntoView({ behavior: 'smooth', block: 'end' });
  }, [messages.length]);

  const np = state?.nowPlaying;
  const liveTs = np ? Math.min(np.durationSeconds || 0, Math.max(0, (clock - np.startedAt) / 1000)) : 0;
  const progressPct = np?.durationSeconds ? Math.min(100, (liveTs / np.durationSeconds) * 100) : 0;

  useEffect(() => {
    const audio = audioRef.current;
    if (!audio || !np) return;
    if (playing) {
      const ts = Math.min(np.durationSeconds || 0, Math.max(0, (Date.now() - np.startedAt) / 1000));
      audio.currentTime = ts;
      audio.play().catch(() => setPlaying(false));
    }
    // Only resync when the track changes.
    // eslint-disable-next-line react-hooks/exhaustive-deps
  }, [np?.trackId]);

  const send = (type, payload = {}) => {
    const sent = socketRef.current?.send(type, payload);
    if (!sent) {
      setToast({ message: 'Still reconnecting — try again in a moment.', tone: 'error' });
      return false;
    }
    return true;
  };

  const addTrack = () => {
    if (!selectedTrack) return;
    if (send('queue.add', { trackId: selectedTrack })) setSelectedTrack('');
  };

  const vote = (trackId) => {
    setVoted((current) => {
      const next = new Set(current);
      if (next.has(trackId)) next.delete(trackId);
      else next.add(trackId);
      return next;
    });
    send('queue.vote', { trackId });
  };

  const sendChat = (event) => {
    event.preventDefault();
    const body = chatInput.trim();
    if (!body) return;
    if (send('chat.send', { body })) {
      setChatInput('');
      send('chat.typing', { typing: false });
    }
  };

  const onChatInput = (value) => {
    setChatInput(value);
    if (!value) {
      send('chat.typing', { typing: false });
      return;
    }
    send('chat.typing', { typing: true });
    clearTimeout(typingTimer.current);
    typingTimer.current = setTimeout(() => send('chat.typing', { typing: false }), 1600);
  };

  const ask = (event) => {
    event.preventDefault();
    const text = question.trim();
    if (!text) return;
    if (!send('ai.ask', { question: text, trackId: np?.trackId || null })) return;
    setQuestion('');
    setAiBusy(true);
    clearTimeout(aiBusyTimer.current);
    aiBusyTimer.current = setTimeout(() => setAiBusy(false), 15000);
  };

  const suggestSegue = async () => {
    if (!np) return;
    setAiBusy(true);
    try {
      const response = await api.segue(loungeId, {
        currentTrackId: np.trackId,
        currentTs: liveTs,
        candidateTrackIds: (state?.queue || []).map((item) => item.trackId),
        currentSentimentScore: state?.sentiment?.score ?? 0
      });
      setAiFeed((current) => [
        { kind: 'segue', id: `segue-${Date.now()}`, ...response },
        ...current
      ].slice(0, 24));
    } catch (err) {
      setToast({ message: err.message, tone: 'error' });
    } finally {
      setAiBusy(false);
    }
  };

  const toggleAudio = async () => {
    const audio = audioRef.current;
    if (!audio) return;
    if (playing) {
      audio.pause();
      setPlaying(false);
      return;
    }
    try {
      audio.currentTime = liveTs;
      await audio.play();
      setPlaying(true);
    } catch {
      setToast({ message: 'Playback was blocked — click Play again.', tone: 'error' });
    }
  };

  const syncAudio = () => {
    const audio = audioRef.current;
    if (!audio) return;
    audio.currentTime = liveTs;
    if (playing) audio.play().catch(() => setPlaying(false));
    setToast({ message: 'Audio synced to the room clock.', tone: 'success' });
  };

  const startRoom = async () => {
    setBusy('start');
    try {
      setState(await api.startLounge(loungeId));
      setToast({ message: 'Room is live.', tone: 'success' });
    } catch (err) {
      setToast({ message: err.message, tone: 'error' });
    } finally {
      setBusy('');
    }
  };

  const endRoom = async () => {
    if (!window.confirm('End this lounge for everyone?')) return;
    setBusy('end');
    try {
      setState(await api.endLounge(loungeId));
    } catch (err) {
      setToast({ message: err.message, tone: 'error' });
    } finally {
      setBusy('');
    }
  };

  const toggleLock = async (locked) => {
    try {
      setState(await api.lockLounge(loungeId, locked));
    } catch (err) {
      setToast({ message: err.message, tone: 'error' });
    }
  };

  const openAnalytics = async () => {
    setAnalyticsOpen(true);
    setAnalytics(null);
    try {
      setAnalytics(await api.analytics(loungeId));
    } catch (err) {
      setToast({ message: err.message, tone: 'error' });
      setAnalyticsOpen(false);
    }
  };

  const changeRole = async (userId, role) => {
    try {
      setState(await api.changeRole(loungeId, userId, role));
    } catch (err) {
      setToast({ message: err.message, tone: 'error' });
    }
  };

  const mutePerson = async (userId, muted) => {
    try {
      setState(await api.muteParticipant(loungeId, userId, muted));
    } catch (err) {
      setToast({ message: err.message, tone: 'error' });
    }
  };

  const removePerson = async (userId) => {
    if (!window.confirm('Remove this listener from the room?')) return;
    try {
      setState(await api.removeParticipant(loungeId, userId));
    } catch (err) {
      setToast({ message: err.message, tone: 'error' });
    }
  };

  const transferHost = async (userId) => {
    if (!window.confirm('Transfer host controls to this member?')) return;
    try {
      setState(await api.transferHost(loungeId, userId));
      setToast({ message: 'Host controls transferred.', tone: 'success' });
    } catch (err) {
      setToast({ message: err.message, tone: 'error' });
    }
  };

  const submitCandidate = () => {
    if (!clashTrack) return;
    if (send('soundclash.submit', { trackId: clashTrack })) setClashTrack('');
  };

  const openBattle = () => {
    const ids = (state?.pendingCandidates || []).map((candidate) => candidate.trackId);
    if (ids.length < 2) {
      setToast({ message: 'Submit at least two tracks to the stage first.', tone: 'error' });
      return;
    }
    send('soundclash.open', { durationSeconds: 90, candidateTrackIds: ids });
  };

  const battleSeconds = state?.soundclash
    ? Math.max(0, Math.ceil((state.soundclash.closesAt - clock) / 1000))
    : 0;

  const queueIds = useMemo(() => new Set((state?.queue || []).map((item) => item.trackId)), [state?.queue]);
  const pendingIds = useMemo(
    () => new Set((state?.pendingCandidates || []).map((candidate) => candidate.trackId)),
    [state?.pendingCandidates]
  );
  const battleIds = useMemo(
    () => new Set((state?.soundclash?.candidates || []).map((candidate) => candidate.trackId)),
    [state?.soundclash]
  );
  const pickable = tracks.filter((track) => track.id !== np?.trackId && !queueIds.has(track.id));
  const clashPickable = tracks.filter(
    (track) => track.id !== np?.trackId && !pendingIds.has(track.id) && !battleIds.has(track.id)
  );

  if (error) {
    return (
      <div className="screen">
        <Topbar />
        <div className="container">
          <Empty title="Lounge unavailable" hint={error} />
          <button className="btn primary" onClick={() => navigate('/dashboard')} type="button">
            Back to dashboard
          </button>
        </div>
      </div>
    );
  }

  if (!state) {
    return (
      <div className="screen">
        <Topbar />
        <div className="container">
          <Spinner label="Joining the lounge…" />
        </div>
      </div>
    );
  }

  const status = String(state.lounge.status || '').toLowerCase();
  const isLive = status === 'live';
  const isScheduled = status === 'scheduled';
  const isEnded = status === 'ended';
  const isHost = state.lounge.hostUserId === user?.id;
  const isAdmin = user?.role === 'ADMIN';
  const canHost = isHost || isAdmin;
  const canControl = state.canControl;
  const connectedCount = (state.participants || []).filter((participant) => participant.connected).length;

  return (
    <div className="screen lounge-screen">
      <Topbar>
        <span className={`status-pill ${statusClass(status)}`}>{status}</span>
        <span className={`conn-pill ${connection}`}>
          <span className="dot" />
          {connection}
          {latency != null && <em>{latency} ms</em>}
        </span>
      </Topbar>

      <main className="container lounge-container">
        <section className="lounge-head card">
          <div className="lounge-head-main">
            <div className="eyebrow">{state.lounge.vibeProfile}</div>
            <h1>
              {state.lounge.hostDisplayName}'s room
              <button
                className="invite-code"
                onClick={() => {
                  navigator.clipboard?.writeText(state.lounge.inviteCode);
                  setToast({ message: 'Invite code copied.', tone: 'success' });
                }}
                title="Copy invite code"
                type="button"
              >
                #{state.lounge.inviteCode}
              </button>
            </h1>
            <div className="meta-row">
              <span className={`status-pill ${statusClass(status)}`}>{status}</span>
              <span>{connectedCount} listening</span>
              <span>{fmt(state.lounge.bpmTolerancePct)}% BPM tolerance</span>
              {state.lounge.soundclashEnabled && <span>Soundclash enabled</span>}
              {state.lounge.locked && <span className="warn">Queue locked</span>}
              {state.lounge.hostDisconnected && <span className="warn">Host away · auto-DJ</span>}
            </div>
          </div>
          <div className="head-actions">
            {isScheduled && canHost && (
              <button className="btn primary" onClick={startRoom} disabled={busy === 'start'} type="button">
                {busy === 'start' ? 'Starting…' : 'Start room'}
              </button>
            )}
            {isLive && canHost && (
              <button className="btn ghost" onClick={endRoom} disabled={busy === 'end'} type="button">
                End room
              </button>
            )}
            {canControl && (
              <button className="btn ghost" onClick={openAnalytics} type="button">
                Analytics
              </button>
            )}
            <button className="btn ghost" onClick={() => navigate('/dashboard')} type="button">
              Leave
            </button>
          </div>
        </section>

        <div className="lounge-grid">
          <div className="col left-col">
            <section className="card now-card">
              <div className="now-head">
                <div>
                  <div className="eyebrow">Now playing</div>
                  <h2>{np?.title || 'Waiting for the first track'}</h2>
                  <div className="artist">{np?.artist || 'The host is cueing something up'}</div>
                </div>
                <div className={`equalizer ${playing ? 'playing' : ''}`} aria-hidden="true">
                  {Array.from({ length: 5 }).map((_, index) => (
                    <span key={index} style={{ animationDelay: `${index * 0.12}s` }} />
                  ))}
                </div>
              </div>

              {np && (
                <>
                  <div className="acoustic-row">
                    <span className="chip">{fmt(np.bpm)} BPM</span>
                    <span className="chip key">{np.camelotKey}</span>
                    <span className="chip">Energy {fmt(np.energy * 100)}%</span>
                    <span className="chip">Valence {fmt(np.valence * 100)}%</span>
                  </div>
                  <div className="progress">
                    <div className="progress-fill" style={{ width: `${progressPct}%` }} />
                  </div>
                  <div className="progress-meta">
                    <span>{fmtTime(liveTs)}</span>
                    <span>{fmtTime(np.durationSeconds)}</span>
                  </div>
                  <div className="now-actions">
                    <audio ref={audioRef} src={np.audioAssetUrl || undefined} preload="none" onEnded={() => setPlaying(false)} />
                    <button className="btn primary" onClick={toggleAudio} type="button">
                      {playing ? 'Pause' : 'Play'}
                    </button>
                    <button className="btn ghost" onClick={syncAudio} type="button">
                      Sync
                    </button>
                    {canControl && (
                      <>
                        <button className="btn ghost" onClick={suggestSegue} disabled={aiBusy} type="button">
                          AI segue
                        </button>
                        <button className="btn accent" onClick={() => send('playback.advance')} type="button">
                          Advance
                        </button>
                      </>
                    )}
                  </div>
                </>
              )}

              <SentimentMeter sentiment={state.sentiment} />
            </section>

            <section className="card ai-card">
              <div className="card-head">
                <h3>AI DJ</h3>
                <span className="ai-live">
                  <span className="dot" /> grounded
                </span>
              </div>
              <form className="ai-ask" onSubmit={ask}>
                <input
                  className="input"
                  value={question}
                  onChange={(event) => setQuestion(event.target.value)}
                  placeholder="Ask about the sample, the artist, or the next transition…"
                  maxLength={500}
                />
                <button className="btn primary small" disabled={!question.trim() || aiBusy} type="submit">
                  {aiBusy ? 'Thinking…' : 'Ask'}
                </button>
              </form>
              <div className="ai-feed">
                {aiBusy && (
                  <div className="ai-thinking">
                    <span className="spinner small" /> grounding the answer in track metadata…
                  </div>
                )}
                {aiFeed.map((item) => (
                  <AiFeedItem key={item.id} item={item} tracks={tracks} />
                ))}
                {!aiFeed.length && !aiBusy && (
                  <div className="empty small">
                    Ask the AI DJ about a sample credit, a glossary term, or the next harmonic move.
                  </div>
                )}
              </div>
            </section>
          </div>

          <div className="col center-col">
            <section className="card queue-card">
              <div className="card-head">
                <h3>
                  Next up <span className="count">{state.queue.length}</span>
                </h3>
                <span className="muted small">{state.lounge.locked ? 'Locked by host' : 'Vote to lift a track'}</span>
              </div>
              <div className="add-row">
                <select
                  className="input"
                  value={selectedTrack}
                  onChange={(event) => setSelectedTrack(event.target.value)}
                  disabled={state.lounge.locked}
                >
                  <option value="">Pick a track for the queue…</option>
                  {pickable.map((track) => (
                    <option key={track.id} value={track.id}>
                      {track.title} · {fmt(track.acoustic?.bpm)} BPM · {track.acoustic?.camelotKey}
                    </option>
                  ))}
                </select>
                <button
                  className="btn primary small"
                  onClick={addTrack}
                  disabled={!selectedTrack || state.lounge.locked}
                  type="button"
                >
                  Add
                </button>
              </div>

              <div className="queue-list">
                {state.queue.map((item, index) => (
                  <div className="queue-row" key={item.trackId}>
                    <span className="queue-pos">{index + 1}</span>
                    <div className="queue-main">
                      <div className="queue-title">{item.title}</div>
                      <div className="queue-meta">
                        {item.artist} · {fmt(item.bpm)} BPM · {item.camelotKey} · added by {item.addedByName || 'guest'}
                      </div>
                    </div>
                    <button
                      className={`vote-btn ${voted.has(item.trackId) ? 'voted' : ''}`}
                      onClick={() => vote(item.trackId)}
                      type="button"
                      title="Vote for this track"
                    >
                      ▲ {item.voteCount}
                    </button>
                    {canControl && (
                      <div className="queue-controls">
                        <button
                          className="btn icon small"
                          title="Play next"
                          onClick={() => send('queue.promote', { trackId: item.trackId })}
                          type="button"
                        >
                          ⤒
                        </button>
                        <button
                          className="btn icon small danger"
                          title="Remove from queue"
                          onClick={() => send('queue.remove', { trackId: item.trackId })}
                          type="button"
                        >
                          ✕
                        </button>
                      </div>
                    )}
                  </div>
                ))}
                {!state.queue.length && (
                  <Empty title="Queue is clear" hint="Add a track from the catalog to keep the set moving." />
                )}
              </div>
            </section>

            <section className="card people-card">
              <div className="card-head">
                <h3>In the room</h3>
                <span className="muted small">
                  {state.participants.length}/{state.lounge.maxParticipants}
                </span>
              </div>
              <div className="people-list">
                {(state.participants || []).map((participant) => (
                  <div className="person" key={participant.userId}>
                    <span className={`presence-dot ${participant.connected ? 'on' : 'off'}`} />
                    <div className="person-main">
                      <span className="person-name">{participant.displayName}</span>
                      <span className="person-meta">
                        {roleLabel(participant.role)}
                        {participant.muted && ' · muted'}
                        {participant.latencyMs > 0 && ` · ${participant.latencyMs} ms`}
                      </span>
                    </div>
                    {canControl && participant.userId !== user?.id && (
                      <div className="person-actions">
                        <button
                          className="btn icon small"
                          title={participant.muted ? 'Unmute' : 'Mute'}
                          onClick={() => mutePerson(participant.userId, !participant.muted)}
                          type="button"
                        >
                          {participant.muted ? '🔊' : '🔇'}
                        </button>
                        <button
                          className="btn icon small"
                          title={participant.role === 'CO_DJ' ? 'Return to listener' : 'Make co-DJ'}
                          onClick={() => changeRole(participant.userId, participant.role === 'CO_DJ' ? 'LISTENER' : 'CO_DJ')}
                          type="button"
                        >
                          {participant.role === 'CO_DJ' ? '★' : '☆'}
                        </button>
                        {isHost && participant.userId !== state.lounge.hostUserId && (
                          <button
                            className="btn icon small"
                            title="Transfer host"
                            onClick={() => transferHost(participant.userId)}
                            type="button"
                          >
                            ♛
                          </button>
                        )}
                        <button
                          className="btn icon small danger"
                          title="Remove"
                          onClick={() => removePerson(participant.userId)}
                          type="button"
                        >
                          ✕
                        </button>
                      </div>
                    )}
                  </div>
                ))}
              </div>
              {canControl && (
                <label className="toggle">
                  <input type="checkbox" checked={!!state.lounge.locked} onChange={(event) => toggleLock(event.target.checked)} />
                  <span>Lock queue additions</span>
                </label>
              )}
            </section>
          </div>

          <div className="col right-col">
            <section className="card chat-card">
              <div className="card-head">
                <h3>Room chat</h3>
                <span className={`sentiment-mini ${sentimentClass(state.sentiment?.bucket)}`}>
                  {state.sentiment?.bucket || 'neutral'} room
                </span>
              </div>
              <div className="chat-scroll">
                {messages.map((message) => (
                  <ChatMessage
                    key={message.id}
                    message={message}
                    mine={message.userId === user?.id}
                    onReact={(messageId, emoji) => send('chat.react', { messageId, emoji })}
                  />
                ))}
                {!messages.length && <div className="empty small">The room is quiet. Say hello.</div>}
                {typing && <div className="typing">{typing.displayName} is typing…</div>}
                <div ref={chatEndRef} />
              </div>
              <form className="chat-form" onSubmit={sendChat}>
                <input
                  className="input"
                  value={chatInput}
                  onChange={(event) => onChatInput(event.target.value)}
                  placeholder="Say something to the room…"
                  maxLength={500}
                />
                <button className="btn primary" disabled={!chatInput.trim()} type="submit">
                  Send
                </button>
              </form>
            </section>

            <section className="card clash-card">
              <div className="card-head">
                <h3>Soundclash</h3>
                <span className={`status-pill ${state.soundclash ? 'live' : 'scheduled'}`}>
                  {state.soundclash ? 'battle live' : 'stage'}
                </span>
              </div>

              {state.soundclash ? (
                <div className="battle">
                  <div className="battle-meta">
                    <span>{battleSeconds}s left</span>
                    <span>{state.soundclash.totalVotes} votes</span>
                  </div>
                  {state.soundclash.candidates.map((candidate) => (
                    <button
                      key={candidate.trackId}
                      className={`battle-candidate ${
                        state.soundclash.winningTrackId === candidate.trackId ? 'winner' : ''
                      }`}
                      onClick={() => send('soundclash.vote', { candidateTrackId: candidate.trackId })}
                      type="button"
                    >
                      <div>
                        <strong>{candidate.title}</strong>
                        <span>
                          {candidate.artist} · {fmt(candidate.bpm)} BPM · {candidate.camelotKey}
                        </span>
                      </div>
                      <span className="battle-votes">{candidate.voteCount}</span>
                    </button>
                  ))}
                  {canControl && (
                    <button className="btn primary small wide" onClick={() => send('soundclash.resolve', { winningTrackId: null })} type="button">
                      Resolve by votes
                    </button>
                  )}
                </div>
              ) : (
                <div className="clash-stage">
                  <div className="clash-pending">
                    {state.pendingCandidates?.length ? (
                      state.pendingCandidates.map((candidate) => (
                        <span className="chip" key={candidate.trackId}>
                          {candidate.title}
                        </span>
                      ))
                    ) : (
                      <span className="muted small">Submit two to four tracks, then open the battle.</span>
                    )}
                  </div>
                  <div className="add-row">
                    <select
                      className="input"
                      value={clashTrack}
                      onChange={(event) => setClashTrack(event.target.value)}
                      disabled={!state.lounge.soundclashEnabled}
                    >
                      <option value="">Submit a candidate…</option>
                      {clashPickable.map((track) => (
                        <option key={track.id} value={track.id}>
                          {track.title} · {fmt(track.acoustic?.bpm)} BPM · {track.acoustic?.camelotKey}
                        </option>
                      ))}
                    </select>
                    <button className="btn ghost small" onClick={submitCandidate} disabled={!clashTrack} type="button">
                      Submit
                    </button>
                  </div>
                  {canControl && (
                    <button
                      className="btn primary small wide"
                      onClick={openBattle}
                      disabled={(state.pendingCandidates?.length || 0) < 2}
                      type="button"
                    >
                      Open battle
                    </button>
                  )}
                </div>
              )}
            </section>
          </div>
        </div>
      </main>

      {toast && <Toast message={toast.message} tone={toast.tone} onClose={() => setToast(null)} />}
      {analyticsOpen && (
        <Modal title="Session analytics" onClose={() => setAnalyticsOpen(false)} wide>
          <AnalyticsContent analytics={analytics} />
        </Modal>
      )}
    </div>
  );
}
