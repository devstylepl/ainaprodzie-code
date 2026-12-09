import { Box, type BoxProps } from '@chakra-ui/react'

const PROSE = {
  '& ul, & ol': { ps: '20px' },
  '& ul': { listStyleType: 'disc' },
  '& ol': { listStyleType: 'decimal' },
  '& li + li': { mt: '3px' },
  '& strong': { fontWeight: 'semibold' },
  '& code': { bg: 'bg.muted', borderRadius: 'stamp', px: '4px', fontFamily: 'mono' },
  '& pre': { bg: 'bg.subtle', borderRadius: 'control', p: '12px', overflowX: 'auto' },
  '& pre code': { bg: 'transparent', px: '0' },
  '& table': { borderCollapse: 'collapse', fontSize: '0.93em', minW: 'full' },
  '& th, & td': {
    borderWidth: '1px',
    borderColor: 'border',
    px: '8px',
    py: '4px',
    textAlign: 'start',
    verticalAlign: 'top',
    overflowWrap: 'normal',
  },
  // The ticket table's header: mono capitals in Ink 2 on a Card.
  '& th': {
    bg: 'bg.subtle',
    color: 'fg.muted',
    fontFamily: 'mono',
    fontSize: '11px',
    fontWeight: '600',
    letterSpacing: '0.06em',
    textTransform: 'uppercase',
    whiteSpace: 'nowrap',
  },
}

/**
 * Text rendered from Markdown, in one style wherever the app shows it (the
 * chat's answers, the knowledge base's articles): lists with their markers,
 * bold, inline code, code blocks and tables. The caller sets the type size and
 * the space between blocks, which differ between a narrow panel and a page,
 * and may add rules of its own through `css`.
 */
export function Prose(props: BoxProps) {
  const { css, ...rest } = props
  return <Box overflowWrap="anywhere" {...rest} css={[PROSE, css]} />
}
