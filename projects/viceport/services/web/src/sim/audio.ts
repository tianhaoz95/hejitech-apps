export type RadioStationId = "vice-fm" | "leonida-lofi" | "off";

export interface RadioStation {
  id: RadioStationId;
  name: string;
  tagline: string;
}

export const RADIO_STATIONS: RadioStation[] = [
  { id: "vice-fm", name: "VICE FM 98.6", tagline: "Outrun Synthwave · Non-Stop" },
  { id: "leonida-lofi", name: "LEONIDA LO-FI", tagline: "Sunset Palms & Chill Beats" },
  { id: "off", name: "RADIO OFF", tagline: "Ocean Breeze Only" },
];

export class ViceAudioEngine {
  private ctx: AudioContext | null = null;
  private masterGain: GainNode | null = null;
  private engineOsc: OscillatorNode | null = null;
  private engineGain: GainNode | null = null;
  private stationIndex = 0;
  private muted = false;
  private stepTimer: number | null = null;
  private step = 0;

  unlock(): void {
    if (this.ctx) {
      if (this.ctx.state === "suspended") {
        void this.ctx.resume();
      }
      return;
    }
    const Ctor =
      window.AudioContext ||
      (window as unknown as { webkitAudioContext?: typeof AudioContext }).webkitAudioContext;
    if (!Ctor) return;

    this.ctx = new Ctor();
    this.masterGain = this.ctx.createGain();
    this.masterGain.gain.value = this.muted ? 0 : 0.28;
    this.masterGain.connect(this.ctx.destination);

    // Subtle engine hum oscillator through a warm lowpass filter
    const filter = this.ctx.createBiquadFilter();
    filter.type = "lowpass";
    filter.frequency.value = 210;

    this.engineGain = this.ctx.createGain();
    this.engineGain.gain.value = 0;

    this.engineOsc = this.ctx.createOscillator();
    this.engineOsc.type = "sawtooth";
    this.engineOsc.frequency.value = 54;
    this.engineOsc.connect(filter);
    filter.connect(this.engineGain);
    this.engineGain.connect(this.masterGain);
    this.engineOsc.start();

    this.startSequencer();
  }

  getCurrentStation(): RadioStation {
    return RADIO_STATIONS[this.stationIndex];
  }

  isMuted(): boolean {
    return this.muted;
  }

  setMuted(muted: boolean): void {
    this.muted = muted;
    if (this.masterGain && this.ctx) {
      this.masterGain.gain.setTargetAtTime(muted ? 0 : 0.28, this.ctx.currentTime, 0.05);
    }
  }

  toggleMute(): boolean {
    this.setMuted(!this.muted);
    return this.muted;
  }

  cycleStation(): RadioStation {
    this.unlock();
    this.stationIndex = (this.stationIndex + 1) % RADIO_STATIONS.length;
    this.step = 0;
    return this.getCurrentStation();
  }

  setStation(id: RadioStationId): RadioStation {
    this.unlock();
    const idx = RADIO_STATIONS.findIndex((s) => s.id === id);
    if (idx >= 0) this.stationIndex = idx;
    return this.getCurrentStation();
  }

  updateEngine(speed: number, isDriving: boolean, boosting: boolean): void {
    if (!this.ctx || !this.engineOsc || !this.engineGain) return;
    const now = this.ctx.currentTime;
    if (!isDriving) {
      this.engineGain.gain.setTargetAtTime(0, now, 0.1);
      return;
    }
    const ratio = Math.min(Math.abs(speed) / 48, 1.3);
    const freq = 48 + ratio * 92 + (boosting ? 28 : 0);
    const vol = 0.045 + ratio * 0.065 + (boosting ? 0.03 : 0);
    this.engineOsc.frequency.setTargetAtTime(freq, now, 0.06);
    this.engineGain.gain.setTargetAtTime(vol, now, 0.08);
  }

  playHorn(): void {
    this.unlock();
    if (!this.ctx || !this.masterGain || this.muted) return;
    const now = this.ctx.currentTime;
    for (const freq of [392, 493.88]) {
      const osc = this.ctx.createOscillator();
      const gain = this.ctx.createGain();
      osc.type = "triangle";
      osc.frequency.setValueAtTime(freq, now);
      gain.gain.setValueAtTime(0.16, now);
      gain.gain.exponentialRampToValueAtTime(0.001, now + 0.34);
      osc.connect(gain);
      gain.connect(this.masterGain);
      osc.start(now);
      osc.stop(now + 0.35);
    }
  }

  playChime(kind: "mission" | "collectible" | "stunt" | "bump"): void {
    if (!this.ctx || !this.masterGain || this.muted) return;
    const now = this.ctx.currentTime;

    if (kind === "bump") {
      const osc = this.ctx.createOscillator();
      const gain = this.ctx.createGain();
      osc.type = "sine";
      osc.frequency.setValueAtTime(120, now);
      osc.frequency.exponentialRampToValueAtTime(42, now + 0.18);
      gain.gain.setValueAtTime(0.26, now);
      gain.gain.exponentialRampToValueAtTime(0.001, now + 0.2);
      osc.connect(gain);
      gain.connect(this.masterGain);
      osc.start(now);
      osc.stop(now + 0.21);
      return;
    }

    const notes =
      kind === "collectible"
        ? [523.25, 659.25, 783.99, 1046.5]
        : kind === "stunt"
          ? [392.0, 523.25, 659.25, 783.99, 1046.5]
          : [440, 554.37, 659.25];

    notes.forEach((n, idx) => {
      if (!this.ctx || !this.masterGain) return;
      const t = now + idx * 0.065;
      const osc = this.ctx.createOscillator();
      const gain = this.ctx.createGain();
      osc.type = kind === "stunt" ? "sawtooth" : "triangle";
      osc.frequency.setValueAtTime(n, t);
      gain.gain.setValueAtTime(0.14, t);
      gain.gain.exponentialRampToValueAtTime(0.001, t + 0.26);
      osc.connect(gain);
      gain.connect(this.masterGain);
      osc.start(t);
      osc.stop(t + 0.28);
    });
  }

  private startSequencer(): void {
    if (this.stepTimer !== null) return;
    const viceBass = [110, 110, 130.81, 110, 87.31, 87.31, 98.0, 98.0];
    const viceLead = [440, 0, 523.25, 587.33, 659.25, 0, 587.33, 523.25];
    const lofiChords = [261.63, 329.63, 392.0, 493.88, 220.0, 261.63, 329.63, 392.0];

    this.stepTimer = window.setInterval(() => {
      if (!this.ctx || !this.masterGain || this.muted) return;
      if (this.ctx.state !== "running") return;
      const station = this.getCurrentStation().id;
      if (station === "off") return;

      const now = this.ctx.currentTime;
      const idx = this.step % 8;
      this.step++;

      if (station === "vice-fm") {
        // Driving 80s synthwave bass pulse
        this.playSynthNote(viceBass[idx], "sawtooth", 0.09, 0.16, 420, now);
        // Kick on even steps
        if (idx % 2 === 0) {
          this.playKick(now);
        }
        // Arp lead
        const lead = viceLead[idx];
        if (lead > 0) {
          this.playSynthNote(lead, "triangle", 0.06, 0.22, 1600, now);
        }
      } else if (station === "leonida-lofi") {
        // Warm sunset lo-fi chords on every 2 steps
        if (idx % 2 === 0) {
          const root = lofiChords[idx];
          this.playSynthNote(root, "sine", 0.065, 0.45, 900, now);
          this.playSynthNote(root * 1.25, "sine", 0.045, 0.45, 900, now);
        }
      }
    }, 240);
  }

  private playSynthNote(
    freq: number,
    type: OscillatorType,
    vol: number,
    dur: number,
    cutoff: number,
    now: number
  ): void {
    if (!this.ctx || !this.masterGain) return;
    const osc = this.ctx.createOscillator();
    const filter = this.ctx.createBiquadFilter();
    const gain = this.ctx.createGain();
    osc.type = type;
    osc.frequency.setValueAtTime(freq, now);
    filter.type = "lowpass";
    filter.frequency.setValueAtTime(cutoff, now);
    gain.gain.setValueAtTime(vol, now);
    gain.gain.exponentialRampToValueAtTime(0.001, now + dur);
    osc.connect(filter);
    filter.connect(gain);
    gain.connect(this.masterGain);
    osc.start(now);
    osc.stop(now + dur + 0.02);
  }

  private playKick(now: number): void {
    if (!this.ctx || !this.masterGain) return;
    const osc = this.ctx.createOscillator();
    const gain = this.ctx.createGain();
    osc.type = "sine";
    osc.frequency.setValueAtTime(135, now);
    osc.frequency.exponentialRampToValueAtTime(40, now + 0.12);
    gain.gain.setValueAtTime(0.16, now);
    gain.gain.exponentialRampToValueAtTime(0.001, now + 0.14);
    osc.connect(gain);
    gain.connect(this.masterGain);
    osc.start(now);
    osc.stop(now + 0.15);
  }

  dispose(): void {
    if (this.stepTimer !== null) {
      clearInterval(this.stepTimer);
      this.stepTimer = null;
    }
    if (this.ctx) {
      void this.ctx.close();
      this.ctx = null;
    }
  }
}
