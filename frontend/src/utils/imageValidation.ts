import { fileTypeFromBlob } from 'file-type'

export const MAX_IMAGE_BYTES = 12 * 1024 * 1024
export const MAX_IMAGE_DIMENSION = 4096

export async function validateImageFile(file: File): Promise<string | null> {
  const detectedType = await fileTypeFromBlob(file)
  if (!detectedType || !['image/jpeg', 'image/png'].includes(detectedType.mime))
    return 'Images must be JPEG or PNG files.'
  if (file.size > MAX_IMAGE_BYTES) return 'Each image must be 12 MB or smaller.'
  const url = URL.createObjectURL(file)
  try {
    const dimensions = await new Promise<{ width: number; height: number }>(
      (resolve, reject) => {
        const image = new Image()
        image.onload = () =>
          resolve({ width: image.width, height: image.height })
        image.onerror = () => reject(new Error('The image could not be read.'))
        image.src = url
      },
    )
    if (
      dimensions.width > MAX_IMAGE_DIMENSION ||
      dimensions.height > MAX_IMAGE_DIMENSION
    )
      return (
        `Images must be ${MAX_IMAGE_DIMENSION}x${MAX_IMAGE_DIMENSION} ` +
        `pixels or smaller. This image is ${dimensions.width}x` +
        `${dimensions.height}.`
      )
  } catch {
    return 'The image could not be read. Please choose a valid JPEG or PNG file.'
  } finally {
    URL.revokeObjectURL(url)
  }
  return null
}
