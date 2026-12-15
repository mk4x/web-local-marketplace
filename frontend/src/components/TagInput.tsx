import { Autocomplete, Chip, TextField } from '@mui/material'
import { useState } from 'react'

type TagInputProps = {
  value: string[]
  onChange: (tags: string[]) => void
}

export default function TagInput({ value, onChange }: TagInputProps) {
  const [inputValue, setInputValue] = useState('')

  return (
    <Autocomplete<string, true, false, true>
      multiple
      freeSolo
      options={[]}
      value={value}
      inputValue={inputValue}
      onInputChange={(_, nextInputValue) => setInputValue(nextInputValue)}
      onChange={(_, tags) => {
        const cleanedTags = tags
          .map((tag) => tag.trim())
          .filter(
            (tag, index, allTags) => tag && allTags.indexOf(tag) === index,
          )

        onChange(cleanedTags)
      }}
      onKeyDown={(event) => {
        if (event.key !== ',') return

        event.preventDefault()
        const tag = inputValue.trim()
        if (tag && !value.includes(tag)) onChange([...value, tag])
        setInputValue('')
      }}
      renderValue={(tags, getItemProps) =>
        tags.map((tag, index) => (
          <Chip
            label={tag}
            size="small"
            {...getItemProps({ index })}
            key={`${tag}-${index}`}
            sx={{
              fontSize: '1rem',
              height: 32,
              '& .MuiChip-label': { px: 1 },
            }}
          />
        ))
      }
      renderInput={(params) => <TextField {...params} label="Tags" />}
      sx={{
        '& .MuiAutocomplete-inputRoot': {
          alignItems: 'center',
          maxHeight: 128,
          overflowY: 'auto',
          py: 0.75,
        },
        '& .MuiAutocomplete-input': {
          fontSize: '1rem',
          minWidth: '120px !important',
        },
      }}
      fullWidth
    />
  )
}
