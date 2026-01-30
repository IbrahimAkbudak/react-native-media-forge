import MediaForge from './NativeMediaForge';

export function multiply(a: number, b: number): number {
  return MediaForge.multiply(a, b);
}

// Image to Video Functions
export function createVideo(imagePath: string, duration: number): Promise<string> {
  return MediaForge.createVideo(imagePath, duration);
}

export function createSlideshow(imagePaths: string[], durationPerImage: number): Promise<string> {
  return MediaForge.createSlideshow(imagePaths, durationPerImage);
}

// Video Processing Functions
export function trimVideo(videoPath: string, startTime: number, endTime: number): Promise<string> {
  return MediaForge.trimVideo(videoPath, startTime, endTime);
}

export function mergeVideos(videoPaths: string[]): Promise<string> {
  return MediaForge.mergeVideos(videoPaths);
}

export function compressVideo(
  videoPath: string,
  quality: 'low' | 'medium' | 'high' = 'medium'
): Promise<string> {
  return MediaForge.compressVideo(videoPath, quality);
}

// Audio Processing Functions
export function mergeAudioVideo(videoPath: string, audioPath: string): Promise<string> {
  return MediaForge.mergeAudioVideo(videoPath, audioPath);
}

export function extractAudio(videoPath: string): Promise<string> {
  return MediaForge.extractAudio(videoPath);
}
