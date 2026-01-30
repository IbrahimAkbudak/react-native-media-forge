import { TurboModuleRegistry, type TurboModule } from 'react-native';

export interface Spec extends TurboModule {
  multiply(a: number, b: number): number;
  
  // Image to Video
  createVideo(imagePath: string, duration: number): Promise<string>;
  createSlideshow(imagePaths: string[], durationPerImage: number): Promise<string>;
  
  // Video Processing
  trimVideo(videoPath: string, startTime: number, endTime: number): Promise<string>;
  mergeVideos(videoPaths: string[]): Promise<string>;
  compressVideo(videoPath: string, quality: string): Promise<string>;
  
  // Audio Processing
  mergeAudioVideo(videoPath: string, audioPath: string): Promise<string>;
  extractAudio(videoPath: string): Promise<string>;
}

export default TurboModuleRegistry.getEnforcing<Spec>('MediaForge');
