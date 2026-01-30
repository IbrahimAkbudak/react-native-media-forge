import { useState } from 'react';
import {
  Text,
  View,
  StyleSheet,
  TouchableOpacity,
  Image,
  Alert,
  TextInput,
  ScrollView,
  ActivityIndicator,
} from 'react-native';
import * as ImagePicker from 'expo-image-picker';
import { Video } from 'expo-av';
import { createVideo } from 'react-native-media-forge';

export default function App() {
  const [selectedImage, setSelectedImage] = useState<string | null>(null);
  const [duration, setDuration] = useState<string>('5');
  const [videoPath, setVideoPath] = useState<string | null>(null);
  const [loading, setLoading] = useState(false);

  const pickImage = async () => {
    try {
      const { status } = await ImagePicker.requestMediaLibraryPermissionsAsync();
      if (status !== 'granted') {
        Alert.alert('İzin Gerekli', 'Galeri erişimi için izin verin');
        return;
      }

      const result = await ImagePicker.launchImageLibraryAsync({
        mediaTypes: ImagePicker.MediaTypeOptions.Images,
        allowsEditing: true,
        quality: 1,
      });

      if (!result.canceled && result.assets[0]) {
        setSelectedImage(result.assets[0].uri);
        setVideoPath(null); // Reset previous video
      }
    } catch (error) {
      Alert.alert('Hata', 'Görüntü seçilemedi');
      console.error(error);
    }
  };

  const handleCreateVideo = async () => {
    if (!selectedImage) {
      Alert.alert('Hata', 'Önce bir görüntü seçin');
      return;
    }

    const durationNum = parseFloat(duration);
    if (isNaN(durationNum) || durationNum <= 0 || durationNum > 60) {
      Alert.alert('Hata', 'Geçerli bir süre girin (0-60 saniye)');
      return;
    }

    setLoading(true);
    try {
      // Remove file:// prefix for Android
      const imagePath = selectedImage.replace('file://', '');
      
      console.log('Creating video from:', imagePath);
      const outputPath = await createVideo(imagePath, durationNum);
      
      console.log('Video created at:', outputPath);
      setVideoPath(`file://${outputPath}`);
      Alert.alert('Başarılı!', `Video oluşturuldu:\n${outputPath}`);
    } catch (error: any) {
      console.error('Video creation error:', error);
      Alert.alert('Hata', error?.message || 'Video oluşturulamadı');
    } finally {
      setLoading(false);
    }
  };

  return (
    <ScrollView style={styles.container} contentContainerStyle={styles.content}>
      <Text style={styles.title}>🎬 Media Forge Test</Text>

      {/* Image Selection */}
      <View style={styles.section}>
        <Text style={styles.sectionTitle}>1. Görüntü Seç</Text>
        <TouchableOpacity style={styles.button} onPress={pickImage}>
          <Text style={styles.buttonText}>📷 Galeri'den Seç</Text>
        </TouchableOpacity>

        {selectedImage && (
          <View style={styles.imageContainer}>
            <Image source={{ uri: selectedImage }} style={styles.previewImage} />
          </View>
        )}
      </View>

      {/* Duration Input */}
      {selectedImage && (
        <View style={styles.section}>
          <Text style={styles.sectionTitle}>2. Video Süresi (saniye)</Text>
          <TextInput
            style={styles.input}
            value={duration}
            onChangeText={setDuration}
            keyboardType="numeric"
            placeholder="5"
            placeholderTextColor="#999"
          />
        </View>
      )}

      {/* Create Video Button */}
      {selectedImage && (
        <View style={styles.section}>
          <Text style={styles.sectionTitle}>3. Video Oluştur</Text>
          <TouchableOpacity
            style={[styles.button, styles.createButton, loading && styles.buttonDisabled]}
            onPress={handleCreateVideo}
            disabled={loading}
          >
            {loading ? (
              <ActivityIndicator color="#fff" />
            ) : (
              <Text style={styles.buttonText}>🎥 Video Oluştur</Text>
            )}
          </TouchableOpacity>
        </View>
      )}

      {/* Video Preview */}
      {videoPath && (
        <View style={styles.section}>
          <Text style={styles.sectionTitle}>✅ Video Hazır!</Text>
          <Video
            source={{ uri: videoPath }}
            style={styles.video}
            useNativeControls
            resizeMode="contain"
            isLooping
          />
          <Text style={styles.videoPath}>📁 {videoPath}</Text>
        </View>
      )}

      {/* Info */}
      <View style={styles.infoBox}>
        <Text style={styles.infoText}>
          ℹ️ Bu uygulama statik görüntüden video oluşturur
        </Text>
        <Text style={styles.infoText}>• H.264 encoding</Text>
        <Text style={styles.infoText}>• 30 FPS, 2 Mbps</Text>
        <Text style={styles.infoText}>• MP4 format</Text>
      </View>
    </ScrollView>
  );
}

const styles = StyleSheet.create({
  container: {
    flex: 1,
    backgroundColor: '#f5f5f5',
  },
  content: {
    padding: 20,
    paddingTop: 60,
  },
  title: {
    fontSize: 28,
    fontWeight: 'bold',
    textAlign: 'center',
    marginBottom: 30,
    color: '#333',
  },
  section: {
    backgroundColor: '#fff',
    borderRadius: 12,
    padding: 20,
    marginBottom: 20,
    shadowColor: '#000',
    shadowOffset: { width: 0, height: 2 },
    shadowOpacity: 0.1,
    shadowRadius: 4,
    elevation: 3,
  },
  sectionTitle: {
    fontSize: 18,
    fontWeight: '600',
    marginBottom: 15,
    color: '#333',
  },
  button: {
    backgroundColor: '#007AFF',
    padding: 16,
    borderRadius: 10,
    alignItems: 'center',
  },
  createButton: {
    backgroundColor: '#34C759',
  },
  buttonDisabled: {
    backgroundColor: '#999',
  },
  buttonText: {
    color: '#fff',
    fontSize: 16,
    fontWeight: '600',
  },
  imageContainer: {
    marginTop: 15,
    alignItems: 'center',
  },
  previewImage: {
    width: '100%',
    height: 200,
    borderRadius: 10,
    resizeMode: 'cover',
  },
  input: {
    backgroundColor: '#f8f8f8',
    padding: 15,
    borderRadius: 10,
    fontSize: 16,
    borderWidth: 1,
    borderColor: '#ddd',
    color: '#333',
  },
  video: {
    width: '100%',
    height: 200,
    borderRadius: 10,
    backgroundColor: '#000',
  },
  videoPath: {
    marginTop: 10,
    fontSize: 12,
    color: '#666',
    textAlign: 'center',
  },
  infoBox: {
    backgroundColor: '#E8F5E9',
    padding: 15,
    borderRadius: 10,
    marginTop: 10,
  },
  infoText: {
    fontSize: 14,
    color: '#2E7D32',
    marginBottom: 5,
  },
});
