import { describe, expect, it } from 'vitest';
import { createRequire } from 'node:module';

const require = createRequire(import.meta.url);
const tl = require('../../android-app/app/src/main/assets/webgl-preview/timeline.js') as {
  createEmptyPreviewState(): PreviewState;
  applyIncrementalUpdate(s: PreviewState, u: Record<string, unknown>): PreviewState;
  cuesAtTime(s: PreviewState, t: number): Array<{ id: string; text: string }>;
  sceneAtTime(s: PreviewState, t: number): { id: string; label: string } | null;
  clipAtTime(s: PreviewState, t: number): { scene: { id: string } | null; effects: Array<{ type: string }> };
  totalDurationMs(s: PreviewState): number;
  segments(s: PreviewState): Array<{ sceneId: string; subtitleCount: number; audioIds: string[]; transition: string | null }>;
};

interface PreviewState {
  durationMs: number;
  subtitles: Array<{ id: string; startMs: number; endMs: number; text: string }>;
  scenes: Array<{ id: string; startMs: number; endMs: number; label: string; transition?: string | null }>;
  audio: Array<{ id: string; kind: string; startMs: number; endMs: number; src: string }>;
  effects: Array<{ id: string; startMs: number; endMs: number; type: string; params?: Record<string, unknown> }>;
  status: string;
  version: number;
}
const { createEmptyPreviewState, applyIncrementalUpdate, cuesAtTime, sceneAtTime, clipAtTime, totalDurationMs, segments } = tl;

describe('webgl preview timeline synchronization', () => {
  it('starts with an empty preview state', () => {
    const s = createEmptyPreviewState();
    expect(s.version).toBe(0);
    expect(s.status).toBe('idle');
    expect(s.subtitles).toHaveLength(0);
  });

  it('after transcription: subtitle segments appear and version bumps', () => {
    let s = createEmptyPreviewState();
    s = applyIncrementalUpdate(s, {
      status: 'transcribing',
      subtitles: [
        { id: 'c1', startMs: 0, endMs: 2500, text: 'Every great story begins' },
        { id: 'c2', startMs: 2500, endMs: 5200, text: 'with a single frame.' },
      ],
      durationMs: 5200,
    });
    expect(s.version).toBe(1);
    expect(s.status).toBe('transcribing');
    expect(cuesAtTime(s, 1000).map((c) => c.text)).toEqual(['Every great story begins']);
    expect(cuesAtTime(s, 3000).map((c) => c.text)).toEqual(['with a single frame.']);
    expect(cuesAtTime(s, 6000)).toHaveLength(0);
  });

  it('after scene analysis: scenes are added and mapped to segments', () => {
    let s = createEmptyPreviewState();
    s = applyIncrementalUpdate(s, { status: 'analyzing', subtitles: [{ id: 'c1', startMs: 0, endMs: 2000, text: 'hi' }], durationMs: 2000 });
    s = applyIncrementalUpdate(s, {
      status: 'analyzing',
      scenes: [
        { id: 'sc1', startMs: 0, endMs: 2000, label: 'Chapter 1', transition: 'fade' },
      ],
    });
    expect(sceneAtTime(s, 500)).toHaveProperty('id', 'sc1');
    expect(sceneAtTime(s, 3000)).toBeNull();
    const segs = segments(s);
    expect(segs[0]).toMatchObject({ sceneId: 'sc1', subtitleCount: 1, transition: 'fade' });
    expect(totalDurationMs(s)).toBe(2000);
  });

  it('after narration: audio is added and clip carries effects', () => {
    let s = createEmptyPreviewState();
    s = applyIncrementalUpdate(s, {
      scenes: [{ id: 'sc1', startMs: 0, endMs: 3000, label: 'S1' }],
      durationMs: 3000,
    });
    s = applyIncrementalUpdate(s, {
      status: 'narrating',
      audio: [{ id: 'vo1', kind: 'narration', startMs: 0, endMs: 3000, src: 'assets://vo1.mp3' }],
      effects: [{ id: 'fx1', startMs: 0, endMs: 1200, type: 'zoom-in', params: { strength: 0.8 } }],
    });
    expect(s.audio).toHaveLength(1);
    expect(s.status).toBe('narrating');
    const clip = clipAtTime(s, 600);
    expect(clip.scene?.id).toBe('sc1');
    expect(clip.effects.map((e) => e.type)).toContain('zoom-in');
    expect(totalDurationMs(s)).toBe(3000);
  });

  it('full pipeline: transcription -> scenes -> narration -> ready', () => {
    let s = createEmptyPreviewState();
    s = applyIncrementalUpdate(s, { status: 'transcribing', subtitles: [
      { id: 'c1', startMs: 0, endMs: 1000, text: 'One' },
      { id: 'c2', startMs: 1000, endMs: 2000, text: 'Two' },
    ], durationMs: 2000 });
    s = applyIncrementalUpdate(s, { scenes: [{ id: 'sc1', startMs: 0, endMs: 2000, label: 'S1' }] });
    s = applyIncrementalUpdate(s, { status: 'narrating', audio: [{ id: 'vo1', kind: 'narration', startMs: 0, endMs: 2000, src: 'x' }] });
    s = applyIncrementalUpdate(s, { status: 'ready' });
    expect(s.status).toBe('ready');
    expect(s.version).toBe(4);
    const seg = segments(s)[0];
    expect(seg?.audioIds).toEqual(['vo1']);
    expect(seg?.subtitleCount).toBe(2);
    expect(cuesAtTime(s, 1500).map((c) => c.text)).toEqual(['Two']);
  });

  it('timeline seek: preview reflects current position synchronously', () => {
    let s = createEmptyPreviewState();
    s = applyIncrementalUpdate(s, {
      subtitles: [
        { id: 'c1', startMs: 0, endMs: 5000, text: 'Scene one' },
        { id: 'c2', startMs: 5000, endMs: 10000, text: 'Scene two' },
      ],
      scenes: [
        { id: 'sc1', startMs: 0, endMs: 5000, label: 'A' },
        { id: 'sc2', startMs: 5000, endMs: 10000, label: 'B' },
      ],
      durationMs: 10000,
    });
    expect(sceneAtTime(s, 7500)?.label).toBe('B');
    expect(cuesAtTime(s, 7500)[0]?.text).toBe('Scene two');
    expect(segments(s)).toHaveLength(2);
  });
});
