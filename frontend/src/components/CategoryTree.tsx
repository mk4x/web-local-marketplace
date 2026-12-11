import { useMemo } from 'react'
import { Box, Paper, Typography } from '@mui/material'
import { RichTreeView } from '@mui/x-tree-view/RichTreeView'

export type CategoryOption = { path: string; label: string }

type Props = {
  categories: CategoryOption[] | undefined
  selectedItems: string[]
  onChange: (items: string[]) => void
  multiSelect?: boolean
}

type TreeItem = { id: string; label: string; children?: TreeItem[] }

function treeItems(categories: CategoryOption[] | undefined): TreeItem[] {
  const nodes = new Map<string, TreeItem>()
  for (const category of categories ?? []) {
    const parts = category.path.split('.')
    for (let index = 0; index < parts.length; index += 1) {
      const path = parts.slice(0, index + 1).join('.')
      if (!nodes.has(path)) {
        nodes.set(path, {
          id: path,
          label: path === category.path ? category.label : parts[index],
          children: [],
        })
      }
    }
  }
  for (const [path, node] of nodes) {
    const parent = path.slice(0, path.lastIndexOf('.'))
    if (parent) nodes.get(parent)?.children?.push(node)
  }
  return [...nodes.values()]
    .filter((node) => !node.id.includes('.'))
    .map((node) => sortTree(node))
}

function sortTree(node: TreeItem): TreeItem {
  return {
    ...node,
    children: node.children
      ?.sort((a, b) => a.label.localeCompare(b.label))
      .map(sortTree),
  }
}

export default function CategoryTree({
  categories,
  selectedItems,
  onChange,
  multiSelect = true,
}: Props) {
  const items = useMemo(() => treeItems(categories), [categories])
  return (
    <Paper variant="outlined" sx={{ p: 1, maxHeight: 300, overflow: 'auto' }}>
      <Typography
        variant="body2"
        color="text.secondary"
        sx={{ px: 1, pb: 0.5 }}
      >
        Categories
      </Typography>
      <Box sx={{ minWidth: 0 }}>
        <RichTreeView
          items={items}
          multiSelect={multiSelect}
          checkboxSelection
          selectedItems={selectedItems}
          onSelectedItemsChange={(_, itemIds) =>
            onChange(
              Array.isArray(itemIds) ? itemIds : itemIds ? [itemIds] : [],
            )
          }
        />
      </Box>
    </Paper>
  )
}
