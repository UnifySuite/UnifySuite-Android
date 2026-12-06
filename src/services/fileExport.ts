import { Capacitor, registerPlugin } from '@capacitor/core';
import { Share } from '@capacitor/share';

interface UnifySuiteFilePlugin {
  saveFile(options: {
    base64Data: string;
    fileName: string;
    mimeType?: string;
  }): Promise<{ fileName: string; location: string }>;
  shareFile(options: {
    base64Data: string;
    fileName: string;
    mimeType?: string;
    title?: string;
    text?: string;
  }): Promise<{ shared: boolean; uri?: string }>;
}

const UnifySuiteFile = registerPlugin<UnifySuiteFilePlugin>('UnifySuiteFile');

function inferMimeType(fileName: string, blobType?: string): string {
  if (blobType && blobType.trim()) {
    return blobType.split(';')[0].trim();
  }
  const ext = fileName.split('.').pop()?.toLowerCase();
  switch (ext) {
    case 'png':
      return 'image/png';
    case 'jpg':
    case 'jpeg':
      return 'image/jpeg';
    case 'webp':
      return 'image/webp';
    case 'bmp':
      return 'image/bmp';
    case 'wav':
      return 'audio/wav';
    case 'pdf':
      return 'application/pdf';
    case 'json':
      return 'application/json';
    case 'csv':
      return 'text/csv';
    case 'txt':
      return 'text/plain';
    default:
      return 'application/octet-stream';
  }
}

function blobToBase64(blob: Blob): Promise<string> {
  return new Promise((resolve, reject) => {
    const reader = new FileReader();
    reader.onloadend = () => {
      const result = typeof reader.result === 'string' ? reader.result : '';
      const commaIdx = result.indexOf(',');
      if (commaIdx >= 0) {
        resolve(result.slice(commaIdx + 1));
      } else if (result) {
        resolve(result);
      } else {
        reject(new Error('Failed to encode file data'));
      }
    };
    reader.onerror = () => reject(reader.error ?? new Error('FileReader error'));
    reader.readAsDataURL(blob);
  });
}

function triggerWebDownload(blob: Blob, fileName: string): void {
  const url = URL.createObjectURL(blob);
  const anchor = document.createElement('a');
  anchor.href = url;
  anchor.download = fileName;
  anchor.style.display = 'none';
  document.body.appendChild(anchor);
  anchor.click();
  document.body.removeChild(anchor);
  window.setTimeout(() => URL.revokeObjectURL(url), 1500);
}

/**
 * Saves a Blob natively to Android Downloads/UnifySuite via MediaStore,
 * or triggers a browser download on web. Returns the saved location string.
 */
export async function saveBlobAsFile(blob: Blob, fileName: string): Promise<string> {
  if (Capacitor.isNativePlatform()) {
    const base64Data = await blobToBase64(blob);
    const mimeType = inferMimeType(fileName, blob.type);
    const result = await UnifySuiteFile.saveFile({ base64Data, fileName, mimeType });
    return result.location || `Downloads/UnifySuite/${fileName}`;
  }

  triggerWebDownload(blob, fileName);
  return fileName;
}

/**
 * Shares a Blob using the native Android FileProvider chooser, Web Share API Level 2 (files),
 * or falls back to saving the file locally.
 */
export async function shareOrSaveBlob(
  blob: Blob,
  fileName: string,
  title: string,
  text: string
): Promise<'shared' | 'saved'> {
  const mimeType = inferMimeType(fileName, blob.type);

  if (Capacitor.isNativePlatform()) {
    try {
      const base64Data = await blobToBase64(blob);
      await UnifySuiteFile.shareFile({
        base64Data,
        fileName,
        mimeType,
        title,
        text,
      });
      return 'shared';
    } catch {
      await saveBlobAsFile(blob, fileName);
      return 'saved';
    }
  }

  try {
    const file = new File([blob], fileName, { type: mimeType });
    if (typeof navigator !== 'undefined' && navigator.canShare && navigator.canShare({ files: [file] })) {
      await navigator.share({
        files: [file],
        title,
        text,
      });
      return 'shared';
    }
  } catch (err) {
    if (err instanceof DOMException && err.name === 'AbortError') {
      return 'shared';
    }
  }

  await saveBlobAsFile(blob, fileName);

  try {
    const canShareCheck = await Share.canShare();
    if (canShareCheck.value && mimeType.startsWith('text/')) {
      const content = await blob.text();
      await Share.share({
        title,
        text: content.slice(0, 4000),
        dialogTitle: title,
      });
      return 'shared';
    }
  } catch {
    // Fallback already saved the file
  }

  return 'saved';
}
