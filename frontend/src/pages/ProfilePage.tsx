import { useMutation, useQuery, useQueryClient } from '@tanstack/react-query'
import { useState } from 'react'
import { getCurrentUser } from '../api/auth'
import { editProfile, getUser } from '../api/users'
import { uploadImages } from '../api/listings'

function ProfileSkeleton() {
  return (
    <div
      className="mx-auto flex max-w-2xl animate-pulse flex-col gap-4"
      aria-busy="true"
      aria-label="Loading profile"
    >
      <div className="flex items-center justify-between">
        <div className="h-7 w-40 rounded bg-gray-200" />
        <div className="h-32 w-32 rounded bg-gray-200" />
      </div>
      <div className="flex flex-col gap-2">
        <div className="h-5 w-12 rounded bg-gray-200" />
        <div className="h-24 w-full rounded bg-gray-200" />
      </div>
      <div className="h-12 w-20 rounded bg-gray-200" />
    </div>
  )
}

export default function ProfilePage() {
  const { data: currentUser, isPending: isCurrentUserPending } = useQuery({
    queryKey: ['current-user'],
    queryFn: getCurrentUser,
  })
  const userId = currentUser?.id ?? ''
  const { data, isPending, error } = useQuery({
    queryKey: ['user', userId],
    queryFn: () => getUser(userId),
    enabled: Boolean(userId),
  })
  // should not really be able to change anything else or picture
  const queryClient = useQueryClient()

  // should not really be able to change anything else or picture
  const [form, setForm] = useState({ bio: '', avatarUrl: '' as string | undefined })
  const [prevData, setPrevData] = useState(data)

  const [uploading, setUploading] = useState(false)
  const [uploadError, setUploadError] = useState<string | null>(null)

  // fill the form when the user has loaded
  if (data !== prevData) {
    setPrevData(data)
    setForm((f) => ({ 
      ...f, 
      bio: data?.bio ?? '', 
      avatarUrl: data?.avatarUrl ?? undefined, 
    }))
  }

  const save = useMutation({
    mutationFn: () =>
      editProfile({
        userId,
        expectedVersion: data!.version,
        bio: form.bio,
        avatarUrl: form.avatarUrl,
      }),
    onSuccess: () =>
      queryClient.invalidateQueries({ queryKey: ['user', userId] }),
  })

  async function onPickAvatar(e: React.ChangeEvent<HTMLInputElement>) {
    const file = e.target.files?.[0]
    e.target.value = ''

    if (!file) return

    setUploading(true)
    setUploadError(null)

    try {
      const [key] = await uploadImages('avatars', [file])
      setForm((f) => ({ ...f, avatarUrl: key }))
    } catch (err) {
      setUploadError(err instanceof Error ? err.message : 'Upload failed')
    } finally {
      setUploading(false)
    }
  }

  const avatarSrc = form.avatarUrl
    ? `/images/${form.avatarUrl}`
    : '/default_pfp.jpg'

  if (isCurrentUserPending) return <ProfileSkeleton />
  if (!currentUser) {
    return (
      <p>
        Please{' '}
        <a href="/auth/login" className="text-blue-600">
          log in with Google
        </a>{' '}
        to view your profile.
      </p>
    )
  }
  if (isPending) return <ProfileSkeleton />
  if (error) return <p>{error.message}</p>
  if (!data) return <p>User not found</p>

  return (
    <div className="mx-auto max-w-2xl flex flex-col gap-4">
      <div className="flex items-center gap-4">
        <h1 className="text-xl">{data.displayName}</h1>
        <img src={avatarSrc} alt="" className="h-32 w-32 rounded object-cover" />
      </div>

      <div className="flex flex-col items-start gap-2">
        <label className="cursor-pointer rounded border px-3 py-2 text-sm">
          {uploading ? 'Uploading…' : 'Change picture'}
          <input
            type="file"
            accept="image/png,image/jpeg"
            className="hidden"
            onChange={onPickAvatar}
            disabled={uploading || save.isPending}
          />
        </label>
        {uploadError && <p className="text-sm text-red-600">{uploadError}</p>}
      </div>

      <form
        onSubmit={(event) => {
          event.preventDefault()
          save.mutate()
        }}
      >
        <div className="flex-col flex">
          <label htmlFor="bio">Bio</label>
          <textarea
            id="bio"
            placeholder="Bio"
            className="rounded border border-gray-300 px-3 py-2 w-xl"
            value={form.bio}
            onChange={(event) => setForm({ ...form, bio: event.target.value })}
          />
        </div>

        <button
          type="submit"
          disabled={save.isPending || uploading}
          className="rounded bg-green-500 p-3 my-3 cursor-pointer"
        >
          {save.isPending ? 'Saving...' : 'Save'}
        </button>
      </form>
    </div>
  )
}